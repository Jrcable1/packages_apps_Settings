// SPDX-License-Identifier: Apache-2.0
package com.android.settings;

import android.app.Activity;
import android.app.KeyguardManager;
import android.os.Bundle;

import com.android.settings.core.SubSettingLauncher;
import com.resurrection.settings.RemixerSection;

/** Signature-protected entry point from SystemUI. Keep SubSettings private. */
public final class PortalDestinationActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            if (getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
            String section = getIntent().getStringExtra("section");
            if (section == null) return;
            int title = switch (section) {
                case "portal" -> R.string.rr_portal_title;
                case "notification_colors" -> R.string.rr_notification_text_colors;
                case "notifications" -> R.string.remixer_notifications;
                case "qs" -> R.string.remixer_qs;
                case "navigation" -> R.string.remixer_navigation;
                case "navbar" -> R.string.remixer_navbar_category;
                case "statusbar" -> R.string.remixer_statusbar;
                case "lockscreen" -> R.string.remixer_lockscreen;
                case "theme" -> R.string.remixer_theme;
                case "misc" -> R.string.remixer_misc;
                default -> 0;
            };
            if (title == 0) return;
            Bundle args = new Bundle();
            args.putString("section", section);
            String key = getIntent().getStringExtra("preference");
            if (key != null) args.putString(SettingsActivity.EXTRA_FRAGMENT_ARG_KEY, key);
            new SubSettingLauncher(this)
                    .setDestination(RemixerSection.class.getName())
                    .setSourceMetricsCategory(46)
                    .setArguments(args)
                    .setTitleRes(title)
                    .launch();
        } finally {
            finish();
        }
    }
}
