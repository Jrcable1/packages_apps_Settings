// SPDX-License-Identifier: Apache-2.0
package com.android.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.util.RrPixelDevice;
import com.android.settingslib.utils.ThreadUtils;

/** Pixel Essentials controls for devices with the required Google services. */
public final class PixelAdaptive {
    private static final String FEATURE = "org.resurrectedremix.feature.PIXEL_ADAPTIVE";
    private static final String SOUND = "rr_pixel_adaptive_sound";
    private static final String AUDIO_CLASS =
            "com.google.android.apps.miphone.aiai.adaptiveaudio.settings.ui.AdaptiveAudioSettingsActivity";
    private static final ComponentName AUDIO = new ComponentName("com.google.android.as", AUDIO_CLASS);
    private static final String TOUCH = "org.resurrectedremix.pixel.touch";
    private static final String TOUCH_KEY = "adaptive_touch_sensitivity_enabled";

    private PixelAdaptive() {}

    private static boolean eligible(PreferenceScreen screen) {
        return screen != null && RrPixelDevice.isPixel()
                && screen.getContext().getPackageManager().hasSystemFeature(FEATURE);
    }

    public static void sound(PreferenceScreen screen) {
        if (!eligible(screen)) return;
        Preference old = screen.findPreference(SOUND);
        if (old != null && old.getParent() != null) old.getParent().removePreference(old);
        if (hasAudioTile(screen)) return;
        PreferenceGroup group = screen.findPreference("audio_category");
        if (group == null) return;
        Context context = screen.getContext();
        PackageManager pm = context.getPackageManager();
        try {
            ActivityInfo info = pm.getActivityInfo(AUDIO, PackageManager.MATCH_SYSTEM_ONLY);
            if (!info.exported || (info.permission != null
                    && context.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)) {
                return;
            }
            Preference entry = new Preference(context);
            entry.setKey(SOUND);
            entry.setTitle(info.loadLabel(pm));
            entry.setOrder(-107);
            entry.setOnPreferenceClickListener(p -> {
                try {
                    context.startActivity(new Intent().setComponent(AUDIO));
                } catch (android.content.ActivityNotFoundException | SecurityException e) {
                    p.setVisible(false);
                }
                return true;
            });
            group.addPreference(entry);
        } catch (PackageManager.NameNotFoundException ignored) {
            // AiAi owns the component state. Never override a disabled activity.
        }
    }

    private static boolean hasAudioTile(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); ++i) {
            Preference p = group.getPreference(i);
            if (("dashboard_tile_pref_" + AUDIO_CLASS).equals(p.getKey())
                    || (p.getIntent() != null && AUDIO.equals(p.getIntent().getComponent()))
                    || (p instanceof PreferenceGroup && hasAudioTile((PreferenceGroup) p))) return true;
        }
        return false;
    }

    public static void touch(PreferenceScreen screen) {
        if (!eligible(screen) || UserHandle.myUserId() != 0) return;
        Context context = screen.getContext();
        Preference manual = screen.findPreference("high_touch_sensitivity_enable");
        PreferenceGroup parent = manual == null ? null : manual.getParent();
        SwitchPreferenceCompat toggle = screen.findPreference(TOUCH_KEY);
        if (toggle == null) {
            toggle = new SwitchPreferenceCompat(context);
            toggle.setKey(TOUCH_KEY);
            toggle.setPersistent(false);
            toggle.setVisible(false);
            toggle.setTitle(R.string.rr_pixel_adaptive_touch);
            toggle.setSummary(R.string.rr_pixel_adaptive_touch_summary);
            toggle.setOnPreferenceChangeListener((p, value) -> {
                request((SwitchPreferenceCompat) p, (boolean) value ? "1" : "0");
                return false;
            });
            if (parent != null) toggle.setOrder(manual.getOrder());
            (parent == null ? screen : parent).addPreference(toggle);
        }
        request(toggle, null);
    }

    private static void request(SwitchPreferenceCompat toggle, String arg) {
        if (!toggle.isEnabled()) return;
        toggle.setEnabled(false);
        Context context = toggle.getContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            int state = callTouch(context, arg);
            ThreadUtils.postOnMainThread(() -> {
                toggle.setChecked(state == 1);
                toggle.setVisible(state == 0 || state == 1);
                toggle.setEnabled(true);
            });
        });
    }

    private static int callTouch(Context context, String arg) {
        try {
            PackageManager pm = context.getPackageManager();
            ProviderInfo provider = pm.resolveContentProvider(TOUCH, PackageManager.MATCH_SYSTEM_ONLY);
            if (provider == null || !TOUCH.equals(provider.packageName)
                    || pm.checkSignatures("android", TOUCH) != PackageManager.SIGNATURE_MATCH) return -1;
            Bundle result = context.getContentResolver().call(Uri.parse("content://" + TOUCH),
                    "adaptive", arg, null);
            return result == null ? -1 : result.getInt("state", -1);
        } catch (RuntimeException e) {
            Log.w("PixelAdaptive", "Touch context unavailable", e);
            return -1;
        }
    }
}
