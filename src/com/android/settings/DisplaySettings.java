/*
 * Copyright (C) 2010 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings;

import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.UserManager;
import android.provider.Settings.Secure;
import android.view.Display;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;

import com.android.internal.util.RrPixelDevice;
import com.android.settingslib.PrimarySwitchPreference;

import com.android.settings.dashboard.DashboardFragment;
import com.android.settings.display.BrightnessLevelPreferenceController;
import com.android.settings.display.CameraGesturePreferenceController;
import com.android.settings.display.DisplayScreen;
import com.android.settings.display.ExternalDisplayPreferenceController;
import com.android.settings.display.LiftToWakePreferenceController;
import com.android.settings.display.ShowOperatorNamePreferenceController;
import com.android.settings.display.TapToWakePreferenceController;
import com.android.settings.display.ThemePreferenceController;
import com.android.settings.display.VrDisplayPreferenceController;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settings.utils.DesktopSettingsUtils;
import com.android.settingslib.core.AbstractPreferenceController;
import com.android.settingslib.core.lifecycle.Lifecycle;
import com.android.settingslib.search.SearchIndexable;

import lineageos.hardware.LineageHardwareManager;

import java.util.ArrayList;
import java.util.List;

// LINT.IfChange
@SearchIndexable(forTarget = SearchIndexable.ALL & ~SearchIndexable.ARC)
public class DisplaySettings extends DashboardFragment {
    private static final String TAG = "DisplaySettings";

    private static final String KEY_HIGH_TOUCH_POLLING_RATE = "high_touch_polling_rate_enable";
    private static final String KEY_HIGH_TOUCH_SENSITIVITY = "high_touch_sensitivity_enable";
    private static final String KEY_PROXIMITY_ON_WAKE = "proximity_on_wake";

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.DISPLAY;
    }

    @Override
    protected String getLogTag() {
        return TAG;
    }

    @Override
    protected int getPreferenceScreenResId() {
        return R.xml.display_settings;
    }

    @Override
    public void onResume() {
        super.onResume();
        PixelAdaptive.touch(getPreferenceScreen());
        updateAutoHbm();
    }

    private void updateAutoHbm() {
        PreferenceGroup group = findPreference("category_brightness");
        if (group == null) return;
        final Context context = group.getContext();
        final String key = "rr_pixel_auto_hbm";
        final String pkg = "org.resurrectedremix.pixel.autohbm";
        final Intent intent = new Intent().setClassName(pkg, pkg + ".AutoHbmActivity");
        PrimarySwitchPreference row = group.findPreference(key);
        Preference level = group.findPreference(getString(R.string.preference_key_brightness_level));
        if (level == null || !supportsAutoHbm(context, intent)) {
            if (row != null) group.removePreference(row);
            return;
        }
        if (row == null) {
            row = new PrimarySwitchPreference(context);
            row.setKey(key);
            row.setPersistent(false);
            row.setTitle(R.string.rr_pixel_auto_hbm_title);
            row.setSummary(R.string.rr_pixel_auto_hbm_summary);
            row.setIntent(intent);
            row.setOnPreferenceChangeListener((pref, value) -> supportsAutoHbm(context, intent)
                    && Secure.putInt(context.getContentResolver(), key, (Boolean) value ? 1 : 0));
            level.setOrder(-2);
            row.setOrder(-1);
            group.addPreference(row);
        }
        row.setChecked(Secure.getInt(context.getContentResolver(), key, 0) == 1);
    }

    private static boolean supportsAutoHbm(Context context, Intent intent) {
        PackageManager pm = context.getPackageManager();
        if (!RrPixelDevice.isPixel() || !pm.hasSystemFeature(
                "org.resurrectedremix.feature.PIXEL_AUTO_HBM")
                || !pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_LIGHT)
                || context.getSystemService(UserManager.class).hasUserRestriction(
                        UserManager.DISALLOW_CONFIG_BRIGHTNESS)
                || pm.resolveActivity(intent, 0) == null) return false;
        try {
            Display display = context.getSystemService(DisplayManager.class)
                    .getDisplay(Display.DEFAULT_DISPLAY);
            BrightnessInfo info = display == null ? null : display.getBrightnessInfo();
            return info != null && info.highBrightnessTransitionPoint > 0
                    && info.highBrightnessTransitionPoint < 1;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);
    }

    @Override
    protected List<AbstractPreferenceController> createPreferenceControllers(Context context) {
        final List<AbstractPreferenceController> controllers =
                buildPreferenceControllers(context, getSettingsLifecycle());

        for (AbstractPreferenceController controller : controllers) {
            if (controller instanceof ExternalDisplayPreferenceController) {
                ((ExternalDisplayPreferenceController) controller).setFragment(this);
            }
        }
        return controllers;
    }

    @Override
    public int getHelpResource() {
        return R.string.help_uri_display;
    }

    private static List<AbstractPreferenceController> buildPreferenceControllers(
            Context context, Lifecycle lifecycle) {
        final List<AbstractPreferenceController> controllers = new ArrayList<>();
        controllers.add(new CameraGesturePreferenceController(context));
        controllers.add(new LiftToWakePreferenceController(context));
        controllers.add(new TapToWakePreferenceController(context));
        controllers.add(new VrDisplayPreferenceController(context));
        controllers.add(new ShowOperatorNamePreferenceController(context));
        controllers.add(new ThemePreferenceController(context));
        controllers.add(new BrightnessLevelPreferenceController(context, lifecycle));

        if (DesktopSettingsUtils.shouldShowTopLevelDeviceCategory(context)) {
            controllers.add(new ExternalDisplayPreferenceController(context, lifecycle));
        }
        return controllers;
    }

    public static final BaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new BaseSearchIndexProvider(R.xml.display_settings) {

                @Override
                public List<String> getNonIndexableKeys(Context context) {
                    List<String> keys = super.getNonIndexableKeys(context);
                    LineageHardwareManager hardware = LineageHardwareManager.getInstance(context);
                    if (!hardware.isSupported(
                            LineageHardwareManager.FEATURE_HIGH_TOUCH_POLLING_RATE)) {
                        keys.add(KEY_HIGH_TOUCH_POLLING_RATE);
                    }
                    if (!hardware.isSupported(
                            LineageHardwareManager.FEATURE_HIGH_TOUCH_SENSITIVITY)) {
                        keys.add(KEY_HIGH_TOUCH_SENSITIVITY);
                    }
                    if (!context.getResources().getBoolean(
                            org.lineageos.platform.internal.R.bool.config_proximityCheckOnWake)) {
                        keys.add(KEY_PROXIMITY_ON_WAKE);
                    }
                    return keys;
                }

                @Override
                public List<AbstractPreferenceController> createPreferenceControllers(
                        Context context) {
                    return buildPreferenceControllers(context, null);
                }
            };

    @Override
    public @Nullable String getPreferenceScreenBindingKey(@NonNull Context context) {
        return DisplayScreen.KEY;
    }
}
// LINT.ThenChange(com.android.settings.display.DisplayScreen.kt,
// com.android.settings.display.DisplayApiScreen.kt)
