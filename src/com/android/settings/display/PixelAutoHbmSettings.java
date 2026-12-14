/*
 * Copyright (C) 2023-2024 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 * Live light meter adapted from Evolution X PixelParts AutoHbmFragment.
 */
package com.android.settings.display;

import static com.android.settingslib.display.BrightnessUtils.GAMMA_SPACE_MAX;
import static com.android.settingslib.display.BrightnessUtils.GAMMA_SPACE_MIN;
import static com.android.settingslib.display.BrightnessUtils.convertLinearToGammaFloat;

import android.app.settings.SettingsEnums;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.provider.Settings.Secure;
import android.view.Display;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.TwoStatePreference;

import com.android.settings.DisplaySettings;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settingslib.widget.SliderPreference;
import com.resurrection.settings.chargereport.ChargeCardPreference;
import com.resurrection.settings.chargereport.HbmChartView;
import com.resurrection.settings.chargereport.HbmHistory;

import java.text.NumberFormat;

/** The sensor is only for the visible meter. DisplayManager owns sunlight policy. */
public final class PixelAutoHbmSettings extends SettingsPreferenceFragment
        implements SensorEventListener {
    private static final String ENABLE = "rr_pixel_auto_hbm";
    private static final String LUX = "rr_pixel_hbm_lux";
    private static final String START = "rr_pixel_hbm_start";
    private static final String STOP = "rr_pixel_hbm_stop";
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mStatus = this::updateStatus;
    private final Runnable mRender = this::renderMeter;
    private final NumberFormat mPercent = NumberFormat.getPercentInstance();
    private int mReading = -1, mAmbient = -1;
    private String mReadingLabel, mAmbientLabel;
    private SensorManager mSensors;
    // Main thread, Settings process only. Retain numbers, never a sensor or a view.
    private static final HbmHistory sHistory = new HbmHistory();
    private static int sUser = -1;
    private static String sDisplay;
    private static final String QUERY = "org.resurrectedremix.pixel.action.QUERY_HBM_LUX";
    private int mRequest;
    private float mEffective = Float.NaN;
    private long mLastReply;
    private boolean mWaiting;
    private ChargeCardPreference mMeter;
    private int mDisplayStatus = R.string.rr_hbm_checking;
    private String mBrightness = "—";
    private TwoStatePreference mSwitch;
    private SliderPreference mThreshold;
    private float mLux = -1;
    private boolean mListening;

    @Override public int getMetricsCategory() { return SettingsEnums.DISPLAY; }
    @Override protected int getPreferenceScreenResId() { return R.xml.rr_pixel_auto_hbm; }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        mSensors = requireContext().getSystemService(SensorManager.class);
        mMeter = findPreference("rr_hbm_meter");
        mThreshold = findPreference(LUX);
        mMeter.setBinder(root -> {
            HbmChartView chart = root.findViewById(R.id.hbm_stage_chart);
            int lux = mLux >= 0 ? Math.round(mLux) : -1;
            if (lux >= 0 && lux != mReading) {
                mReading = lux;
                mReadingLabel = getString(R.string.rr_hbm_lux, lux);
            }
            String reading = lux >= 0 ? mReadingLabel
                    : getString(mListening ? R.string.rr_hbm_waiting : R.string.rr_hbm_unavailable);
            int ambient = Float.isFinite(mEffective) && mEffective >= 0 ? Math.round(mEffective) : -1;
            if (ambient >= 0 && ambient != mAmbient) {
                mAmbient = ambient;
                mAmbientLabel = getString(R.string.rr_hbm_effective, ambient);
            }
            String effective = ambient >= 0 ? mAmbientLabel : getString(R.string.rr_hbm_no_effective);
            int status = mWaiting && mDisplayStatus == R.string.rr_hbm_ready
                    ? R.string.rr_hbm_checking : mDisplayStatus;
            chart.bind(root, sHistory, mThreshold.getValue(), reading, status, mBrightness,
                    mListening && mLux >= 0, effective);
        });
        mSwitch = findPreference(ENABLE);
        mSwitch.setOnPreferenceChangeListener((p, value) -> write(ENABLE, (Boolean) value ? 1 : 0));
        for (String key : new String[]{LUX, START, STOP}) {
            Preference pref = findPreference(key);
            pref.setOnPreferenceChangeListener((p, value) -> {
                if (!write(key, (Integer) value)) return false;
                if (LUX.equals(key)) mHandler.post(mRender);
                return true;
            });
        }
        findPreference("rr_hbm_reset").setOnPreferenceClickListener(p -> {
            if (write(ENABLE, 0)) {
                write(LUX, 20000);
                write(START, 0);
                write(STOP, 1);
            }
            reload();
            return true;
        });
    }

    private boolean write(String key, int value) {
        if (DisplaySettings.supportsAutoHbm(requireContext())
                && Secure.putInt(getContentResolver(), key, value)) return true;
        Toast.makeText(requireContext(), R.string.rr_hbm_failed, Toast.LENGTH_SHORT).show();
        return false;
    }

    private void reload() {
        mSwitch.setChecked(Secure.getInt(getContentResolver(), ENABLE, 0) == 1);
        int lux = Secure.getInt(getContentResolver(), LUX, 20000);
        mThreshold.setValue(Math.max(2, Math.min(60, Math.round(lux / 1000f))) * 1000);
        SliderPreference start = findPreference(START);
        SliderPreference stop = findPreference(STOP);
        start.setValue(Secure.getInt(getContentResolver(), START, 0));
        stop.setValue(Secure.getInt(getContentResolver(), STOP, 1));
        renderMeter();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!DisplaySettings.supportsAutoHbm(requireContext())) {
            finish();
            return;
        }
        Context context = requireContext();
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        String id = display == null ? null : display.getUniqueId();
        if (sUser != context.getUserId() || id == null || !id.equals(sDisplay)) {
            sHistory.clear();
            sUser = context.getUserId();
            sDisplay = id;
        }
        sHistory.advance(SystemClock.elapsedRealtime() / 1000);
        mDisplayStatus = R.string.rr_hbm_checking;
        mEffective = Float.NaN;
        mWaiting = true;
        mLastReply = SystemClock.elapsedRealtime();
        mLux = -1;
        Sensor light = mSensors == null ? null : mSensors.getDefaultSensor(Sensor.TYPE_LIGHT);
        mListening = light != null && mSensors.registerListener(this, light,
                SensorManager.SENSOR_DELAY_NORMAL, mHandler);
        reload();
        updateStatus();
    }

    @Override
    public void onPause() {
        if (mListening) mSensors.unregisterListener(this);
        mListening = false;
        mRequest++; // Ignore results already in flight when the page closes.
        mHandler.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!mListening || event.sensor.getType() != Sensor.TYPE_LIGHT) return;
        float sample = event.values[0];
        if (!Float.isFinite(sample) || sample < 0) return;
        mLux = sample;
        // Retain even brief peaks between UI frames.
        sHistory.record(SystemClock.elapsedRealtime() / 1000, sample);
        // The status tick paints once per second regardless of sensor frequency.
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void renderMeter() {
        mHandler.removeCallbacks(mRender);
        // TYPE_LIGHT can be on-change. Keep a flat trace while the reading is steady.
        long now = SystemClock.elapsedRealtime() / 1000;
        if (mLux >= 0) sHistory.record(now, mLux);
        else sHistory.advance(now);
        mMeter.refresh();
        if (android.util.Log.isLoggable("RRGraphTest", android.util.Log.DEBUG)) {
            android.util.Log.i("RRGraphTest", "hbm t=" + SystemClock.elapsedRealtime() + " lux=" + Math.round(mLux) + " effective=" + mEffective);
        }
    }

    private void queryLux(Context context, Display display) {
        int request = ++mRequest;
        if (display == null || SystemClock.elapsedRealtime() - mLastReply > 2000) {
            mEffective = Float.NaN;
            mWaiting = false;
        }
        if (display == null) return;
        Intent query = new Intent(QUERY).setPackage("android")
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                .putExtra("display", display.getUniqueId());
        context.sendOrderedBroadcast(query, android.Manifest.permission.DEVICE_POWER,
                new BroadcastReceiver() {
                    @Override public void onReceive(Context ignored, Intent intent) {
                        if (request != mRequest) return;
                        Bundle data = getResultExtras(false);
                        mLastReply = SystemClock.elapsedRealtime();
                        mEffective = data == null ? Float.NaN : data.getFloat("lux", Float.NaN);
                        // A missing receiver on older builds leaves BrightnessInfo authoritative.
                        mWaiting = data != null && data.containsKey("lux")
                                && !Float.isFinite(mEffective);
                        if (mHandler.hasCallbacks(mRender)) renderMeter();
                    }
                }, mHandler, 0, null, null);
    }

    private void updateStatus() {
        Context context = requireContext();
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        BrightnessInfo info = display == null ? null : display.getBrightnessInfo();
        boolean auto = Settings.System.getInt(getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
        if (auto) {
            queryLux(context, display);
        } else {
            mRequest++;
            mEffective = Float.NaN;
            mWaiting = false;
        }
        int status = R.string.rr_hbm_ready;
        if (info == null) {
            status = mWaiting ? R.string.rr_hbm_checking : R.string.rr_hbm_unknown;
        } else if (info.highBrightnessMode == BrightnessInfo.HIGH_BRIGHTNESS_MODE_HDR) {
            status = R.string.rr_hbm_hdr;
        } else if (!auto) {
            status = R.string.rr_hbm_manual;
        } else if (info.highBrightnessMode == BrightnessInfo.HIGH_BRIGHTNESS_MODE_SUNLIGHT) {
            status = info.brightness > info.highBrightnessTransitionPoint
                    ? R.string.rr_hbm_sun : R.string.rr_hbm_eligible;
        } else if (!mSwitch.isChecked()) {
            status = R.string.rr_hbm_default;
        }
        mDisplayStatus = status;
        mBrightness = "—";
        // Match BrightnessLevelPreferenceController on the parent Display page.
        if (info != null && Float.isFinite(info.brightness) && info.brightness >= 0
                && info.brightnessMaximum > info.brightnessMinimum) {
            int gamma = convertLinearToGammaFloat(info.brightness, info.brightnessMinimum,
                    info.brightnessMaximum);
            double fraction = (double) (gamma - GAMMA_SPACE_MIN)
                    / (GAMMA_SPACE_MAX - GAMMA_SPACE_MIN);
            mBrightness = mPercent.format(Math.max(0, Math.min(1, fraction)));
        }
        // Coalesce the framework reply and sensor update, with a bounded fallback.
        mHandler.removeCallbacks(mRender);
        if (auto && display != null) mHandler.postDelayed(mRender, 100);
        else renderMeter();
        mHandler.postDelayed(mStatus, 1000);
    }
}
