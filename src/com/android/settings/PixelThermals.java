// SPDX-License-Identifier: Apache-2.0
package com.android.settings;

import android.content.Context;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;

import com.android.internal.util.RrPixelDevice;

/** Both providers use the existing Game Space per-game selections. */
final class PixelThermals implements DefaultLifecycleObserver {
    private static final String PROVIDER = "rr_pixel_game_thermal_provider";
    private static final String KEY = "rr_pixel_game_thermal_mode";
    private static final String FEATURE = "org.resurrectedremix.feature.PIXEL_THERMALS";
    private final PowerManager power;
    private final Preference status;
    private final String[] states;
    private final PowerManager.OnThermalStatusChangedListener listener = this::show;
    private boolean listening;

    static void install(SettingsPreferenceFragment page) {
        PreferenceGroup group = page.findPreference("gaming_profiles");
        if (group == null || !RrPixelDevice.isPixel()) return;
        Context context = group.getContext();
        if (!context.getPackageManager().hasSystemFeature(FEATURE)) return;

        Preference rr = group.findPreference("rr_game_profile_default");
        if (rr == null) return;
        ListPreference provider = group.findPreference(PROVIDER);
        if (provider == null) {
            provider = new ListPreference(context);
            provider.setKey(PROVIDER);
            provider.setOrder(-1);
            provider.setPersistent(false);
            provider.setTitle(R.string.rr_thermal_provider);
            provider.setDialogTitle(R.string.rr_thermal_provider);
            provider.setEntries(R.array.rr_thermal_providers);
            provider.setEntryValues(new String[]{"0", "1"});
            provider.setSummaryProvider(pref -> ((ListPreference) pref).getEntry());
            group.addPreference(provider);
        }
        ListPreference mode = group.findPreference(KEY);
        if (mode == null) {
            mode = new ListPreference(context);
            mode.setKey(KEY);
            mode.setPersistent(false);
            mode.setTitle(R.string.rr_thermals_title);
            mode.setDialogTitle(R.string.rr_thermals_title);
            mode.setEntries(R.array.rr_thermal_modes);
            mode.setEntryValues(new String[]{"1", "2", "3"});
            String[] descriptions = context.getResources().getStringArray(
                    R.array.rr_thermal_descriptions);
            mode.setSummaryProvider(pref -> {
                ListPreference list = (ListPreference) pref;
                int index = list.findIndexOfValue(list.getValue());
                return descriptions[index < 0 ? 0 : index];
            });
            mode.setOnPreferenceChangeListener((pref, value) ->
                    Settings.Secure.putInt(context.getContentResolver(), KEY,
                            Integer.parseInt((String) value)));
            group.addPreference(mode);
        }
        int saved = Settings.Secure.getInt(context.getContentResolver(), KEY, 1);
        mode.setValue(Integer.toString(saved >= 1 && saved <= 3 ? saved : 1));
        Preference status = group.findPreference("rr_pixel_game_thermal_status");
        if (status == null) {
            status = new Preference(context);
            status.setKey("rr_pixel_game_thermal_status");
            status.setPersistent(false);
            status.setSelectable(false);
            status.setTitle(R.string.rr_thermals_status);
            group.addPreference(status);
        }
        final ListPreference pixel = mode;
        boolean active = Settings.Secure.getInt(context.getContentResolver(), PROVIDER, 0) == 1;
        provider.setValue(active ? "1" : "0");
        rr.setEnabled(!active);
        pixel.setEnabled(active);
        provider.setOnPreferenceChangeListener((pref, value) -> {
            boolean usePixel = "1".equals(value);
            if (!Settings.Secure.putInt(context.getContentResolver(), PROVIDER, usePixel ? 1 : 0)) {
                return false;
            }
            rr.setEnabled(!usePixel);
            pixel.setEnabled(usePixel);
            return true;
        });
        page.getViewLifecycleOwner().getLifecycle().addObserver(new PixelThermals(status));
    }

    private PixelThermals(Preference row) {
        status = row;
        Context context = row.getContext();
        power = context.getSystemService(PowerManager.class);
        states = context.getResources().getStringArray(R.array.rr_dash_status);
    }

    private void show(int level) {
        if (level >= 0 && level < states.length) status.setSummary(states[level]);
        else status.setSummary(R.string.rr_thermals_unknown);
    }

    @Override public void onStart(LifecycleOwner owner) {
        show(-1);
        if (power == null) return;
        try {
            power.addThermalStatusListener(listener);
            listening = true;
            show(power.getCurrentThermalStatus());
        } catch (RuntimeException unavailable) {
            show(-1);
        }
    }

    @Override public void onStop(LifecycleOwner owner) {
        if (!listening) return;
        listening = false;
        try {
            power.removeThermalStatusListener(listener);
        } catch (RuntimeException unavailable) {
            show(-1);
        }
    }
}
