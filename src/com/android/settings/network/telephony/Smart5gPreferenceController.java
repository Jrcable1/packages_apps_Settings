/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.settings.network.telephony;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.UserManager;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import com.android.internal.util.RrPixelDevice;

/** Per-subscription Smart 5G. The system service owns modem changes. */
public final class Smart5gPreferenceController extends TelephonyTogglePreferenceController {
    private static final String KEY = "rr_smart_5g_";

    public Smart5gPreferenceController(Context context, String key) {
        super(context, key);
    }

    public void init(int subId) {
        mSubId = subId;
    }

    private boolean hasPixelSmart5g() {
        PackageManager pm = mContext.getPackageManager();
        return RrPixelDevice.supportsSmart5g()
                && pm.hasSystemFeature("org.resurrectedremix.feature.PIXEL_SMART_5G")
                && pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS);
    }

    @Override
    public int getAvailabilityStatus(int subId) {
        if (!hasPixelSmart5g() || !SubscriptionManager.isValidSubscriptionId(subId)) {
            return CONDITIONALLY_UNAVAILABLE;
        }
        UserManager users = mContext.getSystemService(UserManager.class);
        TelephonyManager base = mContext.getSystemService(TelephonyManager.class);
        if (base == null || users == null || !users.isAdminUser()
                || users.hasUserRestriction(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)) {
            return CONDITIONALLY_UNAVAILABLE;
        }
        try {
            TelephonyManager tm = base.createForSubscriptionId(subId);
            long radios = tm.getSupportedRadioAccessFamily();
            if ((radios & TelephonyManager.NETWORK_TYPE_BITMASK_NR) != 0
                    && (radios & TelephonyManager.NETWORK_TYPE_BITMASK_LTE) != 0
                    && tm.isRadioInterfaceCapabilitySupported(
                            TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK)) {
                return AVAILABLE;
            }
        } catch (RuntimeException ignored) {
            // An unavailable radio must not prevent SIM settings from opening.
        }
        return CONDITIONALLY_UNAVAILABLE;
    }

    @Override
    public boolean isChecked() {
        return hasPixelSmart5g() && SubscriptionManager.isValidSubscriptionId(mSubId)
                && Settings.Global.getInt(mContext.getContentResolver(), KEY + mSubId, 0) == 1;
    }

    @Override
    public boolean setChecked(boolean checked) {
        return getAvailabilityStatus(mSubId) == AVAILABLE
                && Settings.Global.putInt(mContext.getContentResolver(), KEY + mSubId,
                        checked ? 1 : 0);
    }
}
