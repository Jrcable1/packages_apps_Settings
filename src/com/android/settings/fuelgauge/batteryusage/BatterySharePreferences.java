// SPDX-License-Identifier: Apache-2.0
package com.android.settings.fuelgauge.batteryusage;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.UserHandle;

import androidx.preference.PreferenceGroup;
import androidx.preference.SeekBarPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.util.RrPixelDevice;
import com.android.settings.R;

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

        mCutoff = new SeekBarPreference(mContext);
        mCutoff.setKey("rr_battery_share_cutoff");
        mCutoff.setPersistent(false);
        mCutoff.setTitle(R.string.rr_battery_share_cutoff);
        mCutoff.setMin(10);
        mCutoff.setMax(50);
        mCutoff.setSeekBarIncrement(1);
        mCutoff.setShowSeekBarValue(true);
        mCutoff.setVisible(false);
        mCutoff.setOnPreferenceChangeListener((pref, value) -> {
            send(new Intent(REQUEST).putExtra("limit", (int) value));
            return true;
        });
        group.addPreference(mCutoff);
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
        mCutoff.setValue(intent.getIntExtra("limit", 20));
    }
}
