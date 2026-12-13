// SPDX-License-Identifier: Apache-2.0
package com.android.settings.fuelgauge.batteryusage;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.SeekBar;

import androidx.preference.PreferenceViewHolder;

import com.android.settings.widget.SeekBarPreference;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class BatterySharePreferencesTest {
    @Test
    public void cutoff_bindAndRebind_displaysSystemUiLimits() {
        Context context = RuntimeEnvironment.application;
        SeekBarPreference cutoff = BatterySharePreferences.createCutoffPreference(context);
        cutoff.setVisible(true);
        View row = LayoutInflater.from(context).inflate(cutoff.getLayoutResource(), null);
        PreferenceViewHolder holder = PreferenceViewHolder.createInstanceForTests(row);
        SeekBar slider = row.findViewById(com.android.internal.R.id.seekbar);

        for (int limit : new int[] {20, 10, 37, 50}) {
            cutoff.setProgress(limit);
            cutoff.onBindViewHolder(holder);
            assertThat(slider.getMin()).isEqualTo(10);
            assertThat(slider.getMax()).isEqualTo(50);
            assertThat(slider.getProgress()).isEqualTo(limit);
        }
    }
}
