// SPDX-License-Identifier: Apache-2.0
package com.android.settings.fuelgauge.batteryusage;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.UserHandle;

import androidx.preference.PreferenceGroup;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.RrPixelDevice;
import com.android.settings.R;
import com.android.settings.Utils;
import com.android.settings.widget.SeekBarPreference;

/** Show controls only after SystemUI has read the actual PowerShare service. */
final class BatterySharePreferences extends BroadcastReceiver {
    private static final String FEATURE = "org.resurrectedremix.feature.PIXEL_BATTERY_SHARE";
    private static final String REQUEST = "org.resurrectedremix.action.BATTERY_SHARE_REQUEST";
    private static final String STATE = "org.resurrectedremix.action.BATTERY_SHARE_STATE";
    private final Context mContext;
    private final SwitchPreferenceCompat mSwitch;
    private final SeekBarPreference mCutoff;
    private boolean mRegistered;

    static BatterySharePreferences attach(PreferenceGroup group) {
        if (group == null || !RrPixelDevice.allowsBatteryShare()
                || UserHandle.myUserId() != UserHandle.USER_SYSTEM
                || !group.getContext().getPackageManager().hasSystemFeature(FEATURE)) {
            return null;
        }
        return new BatterySharePreferences(group);
    }

    private BatterySharePreferences(PreferenceGroup group) {
        mContext = group.getContext();
        mSwitch = new SwitchPreferenceCompat(mContext);
        mSwitch.setKey("rr_battery_share");
        mSwitch.setPersistent(false);
        mSwitch.setTitle(R.string.rr_battery_share_title);
        mSwitch.setVisible(false);
        mSwitch.setOnPreferenceChangeListener((pref, value) -> {
            send(new Intent(REQUEST).putExtra("enabled", (boolean) value));
            return false; // Wait for HAL readback before moving the switch.
        });
        group.addPreference(mSwitch);

        mCutoff = createCutoffPreference(mContext);
        mCutoff.setOnPreferenceChangeListener((pref, value) -> {
            int limit = (int) value;
            updateCutoffLabel(mCutoff, limit);
            send(new Intent(REQUEST).putExtra("limit", limit));
            return true;
        });
        group.addPreference(mCutoff);
    }

    @VisibleForTesting
    static SeekBarPreference createCutoffPreference(Context context) {
        // The Settings layout has a platform seekbar and no AndroidX value TextView.
        SeekBarPreference cutoff = new SeekBarPreference(context);
        cutoff.setLayoutResource(R.layout.preference_widget_seekbar_settings);
        cutoff.setIconSpaceReserved(false);
        cutoff.setKey("rr_battery_share_cutoff");
        cutoff.setPersistent(false);
        cutoff.setMin(10);
        cutoff.setMax(50);
        cutoff.setVisible(false);
        return cutoff;
    }

    private static void updateCutoffLabel(SeekBarPreference cutoff, int limit) {
        String percentage = Utils.formatPercentage(limit);
        cutoff.setTitle(cutoff.getContext().getString(R.string.rr_battery_share_cutoff, percentage));
        cutoff.setSeekBarStateDescription(percentage);
    }

    private void send(Intent intent) {
        mContext.sendBroadcast(intent.setPackage("com.android.systemui")
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY),
                android.Manifest.permission.STATUS_BAR_SERVICE);
    }

    void resume() {
        if (mRegistered) return;
        mContext.registerReceiver(this, new IntentFilter(STATE),
                android.Manifest.permission.STATUS_BAR_SERVICE, null, Context.RECEIVER_EXPORTED);
        mRegistered = true;
        send(new Intent(REQUEST));
    }

    void pause() {
        if (mRegistered) mContext.unregisterReceiver(this);
        mRegistered = false;
        mSwitch.setVisible(false);
        mCutoff.setVisible(false);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!mRegistered || !STATE.equals(intent.getAction())) return;
        boolean available = intent.getBooleanExtra("available", false);
        mSwitch.setVisible(available);
        mCutoff.setVisible(available);
        if (!available) return;
        boolean enabled = intent.getBooleanExtra("enabled", false);
        boolean blocked = intent.getBooleanExtra("blocked", true);
        mSwitch.setChecked(enabled);
        mSwitch.setEnabled(enabled || !blocked);
        mSwitch.setSummary(blocked && !enabled ? R.string.rr_battery_share_blocked
                : R.string.rr_battery_share_summary);
        mCutoff.setProgress(intent.getIntExtra("limit", 20));
        updateCutoffLabel(mCutoff, mCutoff.getProgress());
    }
}
