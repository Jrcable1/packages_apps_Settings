/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.chargereport;

import android.app.AlertDialog;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IThermalService;
import android.os.Looper;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.ServiceManager;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import android.os.Temperature;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.settings.R;
import com.android.settingslib.utils.ThreadUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only, foreground dashboard. Only poll while this card is visible. */
public final class BatteryStage extends LinearLayout {
    private record Sensor(int label, String name) {}
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private TemperatureStore store;
    private long request, stamp;
    private int range;
    private final LinearLayout ranges;
    private final TemperatureGraph batteryGraph;
    private final TextView stats;
    private final LinearLayout thermalTitle;
    private long session;
    private final Map<Sensor, Float> traces = new LinkedHashMap<>();
    private final Map<Sensor, TextView> chips = new LinkedHashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::sample;
    private final TextView percent, status, estimate, capacity, selectedText;
    private final LinearLayout tiles;
    private final HorizontalScrollView strip;
    private final TemperatureGraph graph;
    private ChargeUi.Palette palette;
    private int seed;
    private int generation;
    private boolean running;
    private boolean hasSamples;
    private int styledRange = -1;
    private final android.graphics.Rect visibleBounds = new android.graphics.Rect();
    private Intent latestBattery;
    private boolean registered;
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (running && Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                latestBattery = intent;
            }
        }
    };
    private Sensor selected;

    private AlertDialog picker;

    public BatteryStage(Context context, AttributeSet attrs) {
        super(context, attrs);
        LinearLayout top = row();
        percent = text(40, 700);
        top.addView(percent, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        status = text(13, 600);
        status.setCompoundDrawablePadding(dp(6));
        status.setPadding(dp(10), dp(4), dp(10), dp(4));
        status.setBackground(ChargeUi.outline(context, 0x4DFFFFFF, 16));
        status.setVisibility(GONE);
        top.addView(status);
        addView(top);
        LinearLayout details = row();
        estimate = text(14, 400);
        estimate.setSingleLine(false);
        estimate.setMaxLines(4);
        estimate.setMovementMethod(LinkMovementMethod.getInstance());
        estimate.setLinkTextColor(0xFFFFFFFF);
        capacity = text(14, 400);
        capacity.setPaddingRelative(dp(8), 0, 0, 0);
        details.addView(estimate, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        details.addView(capacity);
        addView(details);
        ranges = row();
        String[] labels = getResources().getStringArray(R.array.rr_dash_ranges);
        range = context.getSharedPreferences("rr_dashboard", Context.MODE_PRIVATE).getInt("range", 1);
        if (range < 0 || range >= labels.length) range = 0;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView choice = text(13, 600);
            choice.setText(labels[i]);
            choice.setGravity(Gravity.CENTER);
            choice.setMinHeight(dp(48));
            choice.setFocusable(true);
            choice.setOnClickListener(v -> {
                range = index;
                context.getSharedPreferences("rr_dashboard", Context.MODE_PRIVATE)
                        .edit().putInt("range", index).apply();
                render();
            });
            ranges.addView(choice, new LayoutParams(dp(48), LayoutParams.WRAP_CONTENT, 1));
        }
        HorizontalScrollView periods = new HorizontalScrollView(context);
        periods.setFillViewport(true);
        periods.setHorizontalScrollBarEnabled(false);
        periods.addView(ranges);
        addView(periods);
        LinearLayout legend = row();
        TextView levelLabel = text(15, 600);
        levelLabel.setText(R.string.rr_dash_level);
        legend.addView(levelLabel, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        TextView charging = text(13, 400);
        charging.setCompoundDrawablePadding(dp(5));
        ChargeUi.dot(charging, context.getString(R.string.rr_dash_charging), 0xFF60E7A3);
        legend.addView(charging);
        addView(legend);
        batteryGraph = new TemperatureGraph(context);
        addView(batteryGraph, new LayoutParams(LayoutParams.MATCH_PARENT, dp(110)));
        thermalTitle = row();
        TextView heading = text(17, 700);
        heading.setText(R.string.rr_dash_temperature);
        thermalTitle.addView(heading, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        TextView live = text(13, 600);
        live.setCompoundDrawablePadding(dp(5));
        ChargeUi.dot(live, context.getString(R.string.rr_dash_live), 0xFF60E7A3);
        thermalTitle.addView(live);
        thermalTitle.setPadding(0, dp(12), 0, dp(4));
        addView(thermalTitle);
        selectedText = text(21, 700);
        selectedText.setMaxLines(2);
        selectedText.setFocusable(true);
        selectedText.setMinHeight(dp(48));
        selectedText.setOnClickListener(v -> choose());
        stats = text(13, 400);
        stats.setSingleLine(false);
        graph = new TemperatureGraph(context);

        strip = new HorizontalScrollView(context);
        strip.setFillViewport(true);
        strip.setHorizontalScrollBarEnabled(false);
        tiles = row();
        strip.addView(tiles);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        addView(strip, params);
        addView(selectedText);
        addView(stats);
        addView(graph, new LayoutParams(LayoutParams.MATCH_PARENT, dp(116)));
        theme();
        hideReadings();
    }

    private int dp(int value) { return Math.round(ChargeUi.dp(getContext(), value)); }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView text(int sp, int weight) {
        return ChargeUi.text(getContext(), "", sp, 0xFFFFFFFF, weight);
    }

    private void theme() {
        int color = getContext().getColor(android.R.color.system_accent1_500);
        if (palette != null && seed == color) return;
        styledRange = -1;
        seed = color;
        palette = new ChargeUi.Palette(getContext());
        setBackground(ChargeUi.stage(getContext(), palette));
        chips.clear();
    }

    public void bind(CharSequence level, CharSequence charge, CharSequence time, CharSequence desc) {
        theme();
        percent.setText(level);
        capacity.setText(charge);
        estimate.setText(time);
        estimate.setContentDescription(desc);
        if (running && selected != null) render();
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible && !running) {
            store = new TemperatureStore(getContext().getApplicationContext());
            session = System.currentTimeMillis();
            running = true;
            try {
                latestBattery = getContext().registerReceiver(batteryReceiver,
                        new IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED);
                registered = true;
            } catch (RuntimeException unavailable) {
                // Fall back to the sticky lookup on devices where registration failed.
                registered = false;
            }
            postOnAnimation(poll);
        } else if (!visible) {
            stop();
        }
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void stop() {
        if (!running) return;
        running = false;
        hasSamples = false;
        if (registered) {
            getContext().unregisterReceiver(batteryReceiver);
            registered = false;
        }
        latestBattery = null;
        IO.execute(store::close);
        store = null;
        request++;
        stamp = 0;

        batteryGraph.show(null, 0, 0, 0, true);
        generation++;
        removeCallbacks(poll);
        main.removeCallbacks(poll);
        if (picker != null) picker.dismiss();
        picker = null;
        traces.clear();
        chips.clear();
        selected = null;
        tiles.removeAllViews();
        selectedText.setText(null);
        status.setVisibility(GONE);
        status.setText(null);
        hideReadings();
    }

    private void hideReadings() {
        graph.show(null, 0, 0, 0, false);
        thermalTitle.setVisibility(GONE);
        stats.setVisibility(GONE);
        graph.setVisibility(GONE);
        selectedText.setVisibility(GONE);
        strip.setVisibility(GONE);
    }

    private static int label(int type) {
        switch (type) {
            case Temperature.TYPE_BATTERY: return R.string.rr_dash_battery;
            case Temperature.TYPE_SKIN: return R.string.rr_dash_surface;
            case Temperature.TYPE_CPU: return R.string.rr_dash_cpu;
            case Temperature.TYPE_GPU: return R.string.rr_dash_gpu;
            case Temperature.TYPE_USB_PORT: return R.string.rr_dash_usb;
            case Temperature.TYPE_MODEM: return R.string.rr_dash_modem;
            case Temperature.TYPE_SOC: return R.string.rr_dash_soc;
            default: return 0;
        }
    }

    private boolean canSample() {
        if (isShown() && getLocalVisibleRect(visibleBounds)) return true;
        if (hasSamples) {
            hasSamples = false;
            IO.execute(store::flush);
        }
        main.postDelayed(poll, 3000);
        return false;
    }

    private void sample() {
        if (!running) return;
        if (!canSample()) return;
        int token = generation;
        Intent cachedBattery = latestBattery;
        Context app = getContext().getApplicationContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            Map<Sensor, Float> readings = new LinkedHashMap<>();
            int severity = -1;
            int charge = -1;
            Map<String, Float> values = new LinkedHashMap<>();
            try {
                IThermalService service = IThermalService.Stub.asInterface(
                        ServiceManager.getService(Context.THERMAL_SERVICE));
                if (service != null) {
                    for (Temperature t : service.getCurrentTemperatures()) {
                        int id = label(t.getType());
                        if (id != 0 && Float.isFinite(t.getValue())) {
                            readings.put(new Sensor(id, TextUtils.isEmpty(t.getName()) ? "HAL" : t.getName()), t.getValue());
                        }
                    }
                }
            } catch (RemoteException | RuntimeException unavailable) {
                // Devices without detailed readings can still expose the battery broadcast.
            }
            try {
                Intent battery = cachedBattery != null ? cachedBattery : app.registerReceiver(
                        null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (battery != null) {
                    int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    if (scale > 0 && level >= 0 && level <= scale) {
                        boolean charging = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
                                == BatteryManager.BATTERY_STATUS_CHARGING;
                        values.put(charging ? TemperatureStore.CHARGING : TemperatureStore.LEVEL,
                                level * 100f / scale);
                    }
                    charge = battery.getIntExtra(BatteryManager.EXTRA_CHARGE_COUNTER, -1);
                    if (battery.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
                        // Use the same pack reading as BatteryStats, even with a battery HAL.
                        readings.keySet().removeIf(s -> s.label() == R.string.rr_dash_battery);
                        readings.put(new Sensor(R.string.rr_dash_battery, ""),
                                battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f);
                    }
                }
            } catch (RuntimeException unavailable) {
                // Leave unavailable readings out.
            }
            try {
                severity = app.getSystemService(PowerManager.class).getCurrentThermalStatus();
            } catch (RuntimeException unavailable) {
                // An unavailable status must never appear as Normal.
            }
            int state = severity;
            int counter = charge;
            main.post(() -> {
                if (!running || generation != token) return;
                if (!canSample()) return;
                hasSamples = true;
                stamp = System.currentTimeMillis();
                long now = stamp, visit = session;
                TemperatureStore db = store;
                readings.forEach((k, v) -> values.put(sensorId(k), v));
                IO.execute(() -> db.append(app, now, visit, values));
                accept(readings, state, counter);
                main.postDelayed(poll, 3000);
            });
        });
    }

    private void accept(Map<Sensor, Float> readings, int state, int counter) {
        theme();
        if (counter <= 0) {
            capacity.setText(null);
        } else {
            capacity.setText(getContext().getString(R.string.battery_charge_counter_summary,
                    counter / 1000));
        }
        String[] names = getResources().getStringArray(R.array.rr_dash_status);
        if (state >= 0 && state < names.length) {
            status.setVisibility(VISIBLE);
            ChargeUi.dot(status, names[state], state == 0 ? 0xFF60E7A3
                    : state < PowerManager.THERMAL_STATUS_SEVERE ? 0xFFFFCB65 : 0xFFFF7676);
            status.setContentDescription(getContext().getString(R.string.rr_dash_severity, names[state]));
        } else {
            status.setVisibility(GONE);
        }
        traces.clear();
        readings.forEach((k, v) -> {
            if (k.label() == R.string.rr_dash_battery) traces.put(k, v);
        });
        traces.putAll(readings);

        if (!traces.containsKey(selected)) {
            selected = traces.keySet().stream().filter(s -> s.label() == R.string.rr_dash_battery)
                    .findFirst().orElse(traces.isEmpty() ? null : traces.keySet().iterator().next());
        }
        render();
    }

    private String name(Sensor key) {
        String label = getContext().getString(key.label());
        if (TextUtils.isEmpty(key.name()) || traces.keySet().stream()
                .filter(s -> s.label() == key.label()).count() < 2) return label;
        return getContext().getString(R.string.rr_dash_sensor_name, label, key.name());
    }

    private String temperature(Sensor key) {
        return getContext().getString(R.string.rr_dash_temp, traces.get(key));
    }

    private String sensorId(Sensor sensor) {
        return getResources().getResourceEntryName(sensor.label()) + ":" + sensor.name();
    }

    private void styleRanges() {
        if (styledRange == range) return;
        styledRange = range;
        for (int i = 0; i < ranges.getChildCount(); i++) {
            View v = ranges.getChildAt(i);
            v.setSelected(i == range);
            v.setBackground(i == range ? ChargeUi.round(getContext(),
                    ChargeUi.alpha(palette.accent, .48f), 24) : null);
        }
    }

    private void render() {
        styleRanges();
        if (!running || stamp == 0) return;
        long id = ++request, now = stamp, visit = session;
        int index = range;
        long window = TemperatureTrace.RANGES[index];
        TemperatureStore db = store;
        String traceId = selected == null ? null : sensorId(selected);
        int width = batteryGraph.getWidth();
        float latest = selected == null ? 0 : traces.get(selected);
        IO.execute(() -> {
            TemperatureTrace battery = db.battery(now, window, width);
            TemperatureTrace data = traceId == null ? null : db.read(traceId, now, window, latest, visit);
            TemperatureTrace.Stats summary = data == null || data.empty() ? null : data.stats();
            TemperatureTrace plot = summary == null ? null : data.plot(now, window, width, false);
            main.post(() -> {
                if (!running || request != id) return;
                batteryGraph.show(battery, now, palette.accent, index, true);
                if (summary == null) return;
                graph.show(plot, now, palette.accent, index, false);
                if (android.util.Log.isLoggable("RRGraphTest", android.util.Log.DEBUG)) {
                    android.util.Log.i("RRGraphTest", "thermal t=" + now + " sensor=" + traceId + " value=" + latest + " range=" + index);
                }
                stats.setVisibility(VISIBLE);
                stats.setText(getContext().getString(R.string.rr_dash_stats,
                        summary.low(), summary.mean(), summary.high()));
            });
        });
        if (selected == null) {
            chips.clear();
            tiles.removeAllViews();
            hideReadings();
            return;
        }
        thermalTitle.setVisibility(VISIBLE);
        selectedText.setVisibility(VISIBLE);
        selectedText.setClickable(traces.size() > 1);
        String title = getContext().getString(R.string.rr_dash_choice, name(selected), temperature(selected));
        selectedText.setText(traces.size() > 1 ? getContext().getString(R.string.rr_dash_more, title) : title);
        graph.setVisibility(VISIBLE);

        strip.setVisibility(traces.size() > 1 ? VISIBLE : GONE);
        if (!chips.keySet().equals(traces.keySet())) {
            chips.clear();
            tiles.removeAllViews();
            for (Sensor key : traces.keySet()) {
                TextView tile = text(13, 600);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(8), dp(4), dp(8), dp(4));
                tile.setMinimumHeight(dp(48));
                tile.setFocusable(true);
                tile.setText(name(key));
                chips.put(key, tile);
                tile.setOnClickListener(v -> select(key));
                LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1);
                if (tiles.getChildCount() > 0) lp.setMarginStart(dp(8));
                tiles.addView(tile, lp);
            }
        }
        chips.forEach((key, tile) -> {
            tile.setContentDescription(getContext().getString(R.string.rr_dash_choice, name(key), temperature(key)));
            boolean active = key.equals(selected);
            if (tile.getBackground() == null || tile.isSelected() != active) {
                tile.setSelected(active);
                tile.setBackground(ChargeUi.round(getContext(), active
                        ? ChargeUi.alpha(palette.accent, .32f) : 0x16FFFFFF, 24));
            }
        });
    }

    private void select(Sensor key) {
        if (traces.containsKey(key)) {
            selected = key;
            render();
        }
    }

    private void choose() {
        List<Sensor> keys = new ArrayList<>(traces.keySet());
        String[] labels = new String[keys.size()];
        for (int i = 0; i < labels.length; i++) {
            Sensor key = keys.get(i);
            labels[i] = getContext().getString(R.string.rr_dash_choice, name(key), temperature(key));
        }
        picker = new AlertDialog.Builder(getContext()).setTitle(R.string.rr_dash_sensor)
                .setItems(labels, (d, i) -> select(keys.get(i))).show();
    }
}
