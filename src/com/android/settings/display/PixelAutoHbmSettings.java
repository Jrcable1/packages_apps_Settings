/*
 * Copyright (C) 2023-2024 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 * Live light meter adapted from Evolution X PixelParts AutoHbmFragment.
 */
package com.android.settings.display;

import android.app.settings.SettingsEnums;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import com.android.settingslib.widget.UsageProgressBarPreference;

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
    private SensorManager mSensors;
    private UsageProgressBarPreference mMeter;
    private TwoStatePreference mSwitch;
    private SliderPreference mThreshold;
    private int mLux;
    private boolean mListening;

    @Override public int getMetricsCategory() { return SettingsEnums.DISPLAY; }
    @Override protected int getPreferenceScreenResId() { return R.xml.rr_pixel_auto_hbm; }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        mSensors = requireContext().getSystemService(SensorManager.class);
        mMeter = findPreference("rr_hbm_meter");
        mSwitch = findPreference(ENABLE);
        mThreshold = findPreference(LUX);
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
        mHandler.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!mListening || event.sensor.getType() != Sensor.TYPE_LIGHT) return;
        float sample = event.values[0];
        if (!Float.isFinite(sample) || sample < 0) return;
        mLux = Math.round(sample);
        if (!mHandler.hasCallbacks(mRender)) mHandler.postDelayed(mRender, 200);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void renderMeter() {
        int threshold = mThreshold.getValue();
        mMeter.setUsageSummary(mLux >= 0 ? getString(R.string.rr_hbm_lux, mLux)
                : getString(mListening ? R.string.rr_hbm_waiting : R.string.rr_hbm_unavailable));
        mMeter.setTotalSummary(getString(R.string.rr_hbm_target, threshold));
        mMeter.setPercent(Math.max(0, Math.min(mLux, threshold)), threshold);
    }

    private void updateStatus() {
        Context context = requireContext();
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        BrightnessInfo info = display == null ? null : display.getBrightnessInfo();
        boolean auto = Settings.System.getInt(getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
        int status = R.string.rr_hbm_ready;
        if (info != null && info.highBrightnessMode == BrightnessInfo.HIGH_BRIGHTNESS_MODE_HDR) {
            status = R.string.rr_hbm_hdr;
        } else if (!auto) {
            status = R.string.rr_hbm_manual;
        } else if (info != null
                && info.highBrightnessMode == BrightnessInfo.HIGH_BRIGHTNESS_MODE_SUNLIGHT) {
            status = R.string.rr_hbm_sun;
        } else if (!mSwitch.isChecked()) {
            status = R.string.rr_hbm_default;
        }
        mMeter.setBottomSummary(getString(status));
        mHandler.postDelayed(mStatus, 1000);
    }
}
