// SPDX-License-Identifier: Apache-2.0
package com.resurrection.settings.chargereport;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import com.android.settings.fuelgauge.batteryusage.DatabaseUtils;

import com.android.settings.fuelgauge.batteryusage.BatteryEvent;
import com.android.settings.fuelgauge.batteryusage.BatteryEventType;

import java.io.File;
import java.util.Calendar;
import java.util.List;
import java.util.TreeMap;
import java.util.Map;

/** Per-user, excluded from backup. Called only on the dashboard's serial I/O queue. */
final class TemperatureStore extends SQLiteOpenHelper {
    static final String PACK = "rr_dash_battery:";
    private final DashboardHistory history = new DashboardHistory();
    private boolean historyLoaded;
    static final String LEVEL = "level";
    static final String CHARGING = "charging";
    private record Level(float value, boolean charging) {}
    private final TreeMap<Long, Level> levels = new TreeMap<>();
    private List<BatteryEvent> events = List.of();
    private boolean initialized;
    private long lastFull;
    private long checked;
    private String loaded;
    private long loadedWindow;
    private TemperatureTrace trace;

    TemperatureStore(Context app) {
        super(app, new File(app.getNoBackupFilesDir(), "rr-temperatures.db").getPath(), null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (sensor TEXT, stamp INTEGER, visit INTEGER, "
                + "value REAL, PRIMARY KEY(sensor, stamp)) WITHOUT ROWID");
        db.execSQL("CREATE INDEX by_time ON samples(stamp)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS samples");
        onCreate(db);
    }

    private void checkCharge(Context app, long now) {
        if (checked != 0 && now >= checked && now - checked < 30000) return;
        checked = now;
        try {
            long full = DatabaseUtils.getLastFullChargeTime(app);
            if (full > 0 && full <= now) lastFull = full;
            events = DatabaseUtils.getBatteryEvents(app, Calendar.getInstance(),
                    TemperatureTrace.cutoff(now, lastFull), List.of(BatteryEventType.FULL_CHARGED,
                            BatteryEventType.EVEN_HOUR, BatteryEventType.POWER_CONNECTED,
                            BatteryEventType.POWER_DISCONNECTED));
        } catch (RuntimeException e) {
            Log.w("BatteryStage", "Full charge timestamp unavailable", e);
        }
    }

    void append(Context app, long now, long visit, Map<String, Float> readings) {
        checkCharge(app, now);
        long cutoff = TemperatureTrace.cutoff(now, lastFull);
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try (SQLiteStatement row = db.compileStatement(
                    "INSERT OR REPLACE INTO samples VALUES (?,?,?,?)")) {
                db.delete("samples", "stamp < ? OR stamp > ?",
                        new String[]{Long.toString(cutoff), Long.toString(now)});
                for (Map.Entry<String, Float> entry : readings.entrySet()) {
                    row.bindString(1, entry.getKey());
                    row.bindLong(2, now);
                    row.bindLong(3, visit);
                    row.bindDouble(4, entry.getValue());
                    row.execute();
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (RuntimeException e) {
            Log.w("BatteryStage", "Unable to persist temperature samples", e);
        }
        if (!historyLoaded) {
            historyLoaded = true;
            history.load(app, cutoff, now);
        }
        history.records.headMap(cutoff).clear();
        levels.headMap(cutoff).clear();
        levels.tailMap(now, false).clear();
        if (!initialized) {
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT stamp, value, sensor FROM samples WHERE sensor IN (?,?) "
                    + "AND stamp BETWEEN ? AND ? ORDER BY stamp",
                    new String[]{LEVEL, CHARGING, Long.toString(cutoff), Long.toString(now)})) {
                while (c.moveToNext()) {
                    levels.put(c.getLong(0), new Level(c.getFloat(1), CHARGING.equals(c.getString(2))));
                }
                initialized = true;
            } catch (RuntimeException e) {
                Log.w("BatteryStage", "Battery history unavailable", e);
            }
        }
        boolean charging = readings.containsKey(CHARGING);
        Float level = readings.get(charging ? CHARGING : LEVEL);
        if (level != null) levels.put(now, new Level(level, charging));
        if (loaded != null && readings.containsKey(loaded)) {
            trace.add(now, readings.get(loaded), visit);
        }
    }

    // Use the same system checkpoints as Battery usage without starting a service.
    TemperatureTrace battery(long now, long window) {
        long cutoff = TemperatureTrace.cutoff(now, lastFull);
        long start = Math.max(now - window, cutoff);
        TreeMap<Long, Level> merged = new TreeMap<>();
        for (BatteryEvent event : events) {
            long time = event.getTimestamp();
            int value = event.getBatteryLevel();
            if (time < cutoff || time > now || value < 0 || value > 100) continue;
            merged.put(time, new Level(value, event.getType() == BatteryEventType.POWER_CONNECTED));
        }
        history.records.tailMap(start).forEach((time, sample) ->
                merged.put(time, new Level(sample.level(), sample.charging())));
        merged.putAll(levels.tailMap(start));
        TemperatureTrace result = new TemperatureTrace();
        for (var entry : merged.tailMap(start).entrySet()) {
            Level level = entry.getValue();
            result.add(entry.getKey(), level.value(), level.charging() ? 1 : 0);
        }
        return result;
    }

    TemperatureTrace read(String key, long now, long window, float latest, long visit) {
        long start = Math.max(now - window, TemperatureTrace.cutoff(now, lastFull));
        if (!key.equals(loaded) || loadedWindow != window) {
            loaded = key;
            loadedWindow = window;
            trace = new TemperatureTrace();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT stamp,value,visit FROM samples WHERE sensor=? AND stamp>=? "
                            + "AND stamp<=? ORDER BY stamp",
                    new String[]{key, Long.toString(start), Long.toString(now)})) {
                while (c.moveToNext()) trace.add(c.getLong(0), c.getFloat(1), c.getLong(2));
            } catch (RuntimeException e) {
                Log.w("BatteryStage", "Unable to read temperature history", e);
            }
            trace.add(now, latest, visit);
        }
        trace.trim(start);
        if (!PACK.equals(key)) return trace.snapshot();
        return trace.withBatteryHistory(history.records.tailMap(start));
    }
}
