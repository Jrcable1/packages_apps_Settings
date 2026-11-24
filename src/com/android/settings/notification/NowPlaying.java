/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.notification;

import android.content.Context;
import android.hardware.soundtrigger.SoundTrigger;
import android.media.soundtrigger.SoundTriggerManager;
import android.util.Log;

import com.android.settings.R;

/** Whether Now Playing can run: ASI crashes turning it on when no sound trigger HAL exists. */
public final class NowPlaying {
    private static final String TAG = "NowPlaying";
    private static Boolean sHasModule;

    private NowPlaying() {}

    public static boolean isSupported(Context context) {
        return context.getResources().getBoolean(R.bool.config_show_now_playing)
                && hasSoundTriggerModule();
    }

    private static synchronized boolean hasSoundTriggerModule() {
        if (sHasModule == null) {
            try {
                sHasModule = SoundTriggerManager.listModuleProperties().stream().anyMatch(
                        p -> !SoundTrigger.FAKE_HAL_ARCH.equals(p.getSupportedModelArch()));
            } catch (RuntimeException e) {
                Log.w(TAG, "Can't list sound trigger modules", e);
                return false;
            }
        }
        return sHasModule;
    }
}
