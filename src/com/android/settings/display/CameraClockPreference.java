// SPDX-License-Identifier: Apache-2.0
package com.android.settings.display;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Display;
import android.view.Surface;

import androidx.preference.ListPreference;
import androidx.preference.PreferenceGroup;

import com.android.internal.policy.SystemBarUtils;
import com.android.internal.util.CameraClockGeometry;
import com.android.settings.R;

import java.util.ArrayList;

/** Optional camera layout above the regular RR clock position, shared by all device trees. */
public final class CameraClockPreference extends ListPreference
        implements DisplayManager.DisplayListener {
    private final DisplayManager displays;

    public static void install(PreferenceGroup group) {
        if (group == null) return;
        CameraClockPreference pref = group.findPreference(CameraClockGeometry.SETTING);
        if (pref == null) {
            pref = new CameraClockPreference(group.getContext());
            group.addPreference(pref);
        }
        pref.refresh();
    }

    private CameraClockPreference(Context context) {
        super(context);
        displays = context.getSystemService(DisplayManager.class);
        setKey(CameraClockGeometry.SETTING);
        setPersistent(false);
        setOrder(-1);
        setTitle(R.string.rr_camera_clock_title);
        setDialogTitle(R.string.rr_camera_clock_title);
        setNegativeButtonText(android.R.string.cancel);
        setOnPreferenceChangeListener((pref, value) -> {
            if (Settings.System.putInt(context.getContentResolver(), CameraClockGeometry.SETTING,
                    Integer.parseInt((String) value))) refresh();
            // refresh() always reads the effective user setting.
            return false;
        });
    }

    @Override public void onAttached() {
        super.onAttached();
        displays.registerDisplayListener(this, null);
        refresh();
    }

    @Override public void onDetached() {
        displays.unregisterDisplayListener(this);
        super.onDetached();
    }

    @Override public void onDisplayChanged(int id) { refresh(); }
    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayRemoved(int id) {}

    private CameraClockGeometry measure() {
        Context context = getContext();
        Display display = context.getDisplay();
        Configuration config = context.getResources().getConfiguration();
        if (display == null || display.getRotation() != Surface.ROTATION_0
                || config.orientation != Configuration.ORIENTATION_PORTRAIT) return null;
        Point pixels = new Point();
        display.getRealSize(pixels);
        var metrics = context.getResources().getDisplayMetrics();
        int sp = Settings.System.getInt(context.getContentResolver(),
                "status_bar_clock_size", 0);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                sp > 0 ? sp : 14, metrics));
        paint.setFakeBoldText(Settings.System.getInt(context.getContentResolver(),
                "status_bar_clock_bold", 0) != 0);
        return CameraClockGeometry.measure(display.getCutout(), pixels.x,
                SystemBarUtils.getStatusBarHeight(context), metrics, paint, config.getLocales().get(0));
    }

    private void refresh() {
        Context context = getContext();
        int saved = Settings.System.getInt(context.getContentResolver(),
                CameraClockGeometry.SETTING, CameraClockGeometry.OFF);
        CameraClockGeometry fit = measure();
        boolean above = fit != null && fit.above;
        boolean curve = fit != null && fit.curveHeight > 0;
        boolean split = fit != null && fit.split;
        setVisible(above || split || saved != CameraClockGeometry.OFF);
        if (!isVisible()) return;
        ArrayList<CharSequence> labels = new ArrayList<>();
        ArrayList<CharSequence> values = new ArrayList<>();
        labels.add(context.getText(R.string.rr_camera_clock_off));
        values.add(String.valueOf(CameraClockGeometry.OFF));
        if (above) {
            labels.add(context.getText(R.string.rr_camera_clock_above));
            values.add(String.valueOf(CameraClockGeometry.ABOVE));
        }
        if (curve) {
            labels.add(context.getText(R.string.rr_camera_clock_curve));
            values.add(String.valueOf(CameraClockGeometry.CURVE));
        }
        if (split) {
            labels.add(context.getText(R.string.rr_camera_clock_split));
            values.add(String.valueOf(CameraClockGeometry.SPLIT));
        }
        setEntries(labels.toArray(new CharSequence[0]));
        setEntryValues(values.toArray(new CharSequence[0]));
        setValue(String.valueOf(saved));
        if (saved == CameraClockGeometry.CURVE) {
            setSummary(curve ? R.string.rr_camera_clock_curve : R.string.rr_camera_clock_curve_fallback);
        } else if ((!above && !split) || (saved == CameraClockGeometry.SPLIT && !split)) {
            setSummary(R.string.rr_camera_clock_fallback);
        } else if (!above && saved == CameraClockGeometry.ABOVE) {
            setSummary(R.string.rr_camera_clock_split_fallback);
        } else if (saved == CameraClockGeometry.SPLIT) {
            setSummary(R.string.rr_camera_clock_split);
        } else if (saved == CameraClockGeometry.ABOVE) {
            setSummary(R.string.rr_camera_clock_above);
        } else {
            setSummary(above ? R.string.rr_camera_clock_hint : R.string.rr_camera_clock_no_room);
        }
    }
}
