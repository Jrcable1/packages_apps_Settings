// SPDX-License-Identifier: Apache-2.0
package com.android.settings;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;

import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.util.RrPixelDevice;
import com.android.settingslib.utils.ThreadUtils;

public final class PixelVibration extends ContentObserver {
    private static final String HOST = "org.resurrectedremix.pixel.haptics";
    private static final String KEY = "adaptive_haptics_v2_enable";
    private static final String MASTER = "vibrate_on";
    private final PreferenceScreen screen;
    private final ContentResolver resolver;
    private final SwitchPreferenceCompat toggle;
    private boolean detached;

    public static PixelVibration attach(PreferenceScreen screen) {
        if (screen == null || !RrPixelDevice.isPixel() || UserHandle.myUserId() != 0) return null;
        PackageManager pm = screen.getContext().getPackageManager();
        if (!pm.hasSystemFeature("org.resurrectedremix.feature.PIXEL_ADAPTIVE")) return null;
        ProviderInfo provider = pm.resolveContentProvider(HOST, PackageManager.MATCH_SYSTEM_ONLY);
        if (provider == null || !HOST.equals(provider.packageName)
                || pm.checkSignatures("android", HOST) != PackageManager.SIGNATURE_MATCH) return null;
        return new PixelVibration(screen);
    }

    private PixelVibration(PreferenceScreen screen) {
        super(new Handler(Looper.getMainLooper()));
        this.screen = screen;
        Context context = screen.getContext();
        resolver = context.getContentResolver();
        toggle = new SwitchPreferenceCompat(context);
        toggle.setPersistent(false);
        toggle.setKey(KEY);
        toggle.setTitle(R.string.rr_pixel_adaptive_vibration);
        toggle.setSummary(R.string.rr_pixel_adaptive_vibration_summary);
        toggle.setOnPreferenceChangeListener((p, value) ->
                Settings.Secure.putInt(resolver, KEY, (boolean) value ? 1 : 0));
        ThreadUtils.postOnBackgroundThread(() -> {
            try {
                Bundle status = resolver.call(HOST, "status", null, null);
                if (status != null && status.getBoolean("ready")) {
                    ThreadUtils.postOnMainThread(this::show);
                }
            } catch (RuntimeException ignored) {
                // Host unavailable. Leave the page unchanged.
            }
        });
    }

    private void show() {
        if (detached) return;
        resolver.registerContentObserver(Settings.Secure.getUriFor(KEY), false, this);
        resolver.registerContentObserver(Settings.System.getUriFor(MASTER), false, this);
        screen.addPreference(toggle);
        onChange(false);
    }

    @Override public void onChange(boolean selfChange) {
        if (detached) return;
        toggle.setEnabled(Settings.System.getInt(resolver, MASTER, 1) != 0);
        toggle.setChecked(Settings.Secure.getInt(resolver, KEY, 0) != 0);
    }

    public void detach() {
        detached = true;
        resolver.unregisterContentObserver(this);
        screen.removePreference(toggle);
    }
}
