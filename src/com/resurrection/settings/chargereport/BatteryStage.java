/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.chargereport;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IThermalService;
import android.os.Looper;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.Temperature;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.settings.R;
import com.android.settingslib.utils.ThreadUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only, foreground dashboard. Only poll while this card is visible. */
public final class BatteryStage extends LinearLayout {
    private record Sensor(int label, String name) {}
    // Main-thread cache only. No Context, Views or background sampler survive a visit.
    private static final Map<Sensor, TemperatureTrace> recent = new LinkedHashMap<>();
    private static final Handler expiry = new Handler(Looper.getMainLooper());
    private static Sensor lastSelected;
    private static final Runnable forget = () -> {
        recent.clear();
        lastSelected = null;
    };
    private static int user = -1;
    private static long nextSession;
    private long session;
    private final Map<Sensor, TemperatureTrace> traces = new LinkedHashMap<>();
    private final Map<Sensor, TextView> chips = new LinkedHashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::sample;
    private final TextView percent, status, estimate, capacity, selectedText;
    private final LinearLayout tiles;
    private final HorizontalScrollView strip;
    private final TemperatureGraph graph;
    private ChargeUi.Palette palette;
    private int seed;
    private int generation;
    private boolean running;
    private Sensor selected;
    private Sensor preferred;
    private AlertDialog picker;

    public BatteryStage(Context context, AttributeSet attrs) {
        super(context, attrs);
        LinearLayout top = row();
        percent = text(40, 700);
        top.addView(percent, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        status = text(13, 600);
        status.setCompoundDrawablePadding(dp(6));
        status.setPadding(dp(10), dp(4), dp(10), dp(4));
        status.setBackground(ChargeUi.outline(context, 0x4DFFFFFF, 16));
        status.setVisibility(GONE);
        top.addView(status);
        addView(top);
        LinearLayout details = row();
        estimate = text(14, 400);
        estimate.setSingleLine(false);
        estimate.setMaxLines(4);
        estimate.setMovementMethod(LinkMovementMethod.getInstance());
        estimate.setLinkTextColor(0xFFFFFFFF);
        capacity = text(14, 400);
        capacity.setPaddingRelative(dp(8), 0, 0, 0);
        details.addView(estimate, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        details.addView(capacity);
        addView(details);
        selectedText = text(15, 600);
        selectedText.setMaxLines(2);
        selectedText.setFocusable(true);
        selectedText.setMinHeight(dp(48));
        selectedText.setOnClickListener(v -> choose());
        addView(selectedText);
        graph = new TemperatureGraph(context);
        addView(graph, new LayoutParams(LayoutParams.MATCH_PARENT, dp(116)));
        strip = new HorizontalScrollView(context);
        strip.setFillViewport(true);
        strip.setHorizontalScrollBarEnabled(false);
        tiles = row();
        strip.addView(tiles);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        addView(strip, params);
        theme();
        hideReadings();
    }

    private int dp(int value) { return Math.round(ChargeUi.dp(getContext(), value)); }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView text(int sp, int weight) {
        return ChargeUi.text(getContext(), "", sp, 0xFFFFFFFF, weight);
    }

    private void theme() {
        int color = getContext().getColor(android.R.color.system_accent1_500);
        if (palette != null && seed == color) return;
        seed = color;
        palette = new ChargeUi.Palette(getContext());
        setBackground(ChargeUi.stage(getContext(), palette));
        chips.clear();
    }

    public void bind(CharSequence level, CharSequence charge, CharSequence time, CharSequence desc) {
        theme();
        percent.setText(level);
        capacity.setText(charge);
        estimate.setText(time);
        estimate.setContentDescription(desc);
        if (running && selected != null) render();
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible && !running) {
            expiry.removeCallbacks(forget);
            if (user != getContext().getUserId()) forget.run();
            user = getContext().getUserId();
            session = ++nextSession;
            preferred = lastSelected;
            traces.putAll(recent);
            recent.clear();
            running = true;
            sample();
        } else if (!visible) {
            stop();
        }
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void stop() {
        if (!running) return;
        running = false;
        if (session == nextSession && user == getContext().getUserId()) {
            recent.clear();
            lastSelected = selected;
            recent.putAll(traces);
            expiry.postDelayed(forget, TemperatureTrace.WINDOW * 1000L);
        }
        generation++;
        main.removeCallbacks(poll);
        if (picker != null) picker.dismiss();
        picker = null;
        traces.clear();
        chips.clear();
        selected = null;
        tiles.removeAllViews();
        selectedText.setText(null);
        status.setVisibility(GONE);
        status.setText(null);
        hideReadings();
    }

    private void hideReadings() {
        graph.show(null, 0, 0);
        graph.setVisibility(GONE);
        selectedText.setVisibility(GONE);
        strip.setVisibility(GONE);
    }

    private static int label(int type) {
        switch (type) {
            case Temperature.TYPE_BATTERY: return R.string.rr_dash_battery;
            case Temperature.TYPE_SKIN: return R.string.rr_dash_surface;
            case Temperature.TYPE_CPU: return R.string.rr_dash_cpu;
            case Temperature.TYPE_GPU: return R.string.rr_dash_gpu;
            case Temperature.TYPE_USB_PORT: return R.string.rr_dash_usb;
            case Temperature.TYPE_MODEM: return R.string.rr_dash_modem;
            case Temperature.TYPE_SOC: return R.string.rr_dash_soc;
            default: return 0;
        }
    }

    private void sample() {
        if (!running) return;
        int token = generation;
        Context app = getContext().getApplicationContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            Map<Sensor, Float> readings = new LinkedHashMap<>();
            int severity = -1;
            int charge = -1;
            try {
                IThermalService service = IThermalService.Stub.asInterface(
                        ServiceManager.getService(Context.THERMAL_SERVICE));
                if (service != null) {
                    for (Temperature t : service.getCurrentTemperatures()) {
                        int id = label(t.getType());
                        if (id != 0 && Float.isFinite(t.getValue())) {
                            readings.put(new Sensor(id, t.getName()), t.getValue());
                        }
                    }
                }
            } catch (RemoteException | RuntimeException unavailable) {
                // Devices without detailed readings can still expose the battery broadcast.
            }
            try {
                Intent battery = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (battery != null) {
                    charge = battery.getIntExtra(BatteryManager.EXTRA_CHARGE_COUNTER, -1);
                    if (battery.hasExtra(BatteryManager.EXTRA_TEMPERATURE)
                            && readings.keySet().stream().noneMatch(s -> s.label() == R.string.rr_dash_battery)) {
                        readings.put(new Sensor(R.string.rr_dash_battery, ""),
                                battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f);
                    }
                }
            } catch (RuntimeException unavailable) {
                // Leave unavailable readings out.
            }
            try {
                severity = app.getSystemService(PowerManager.class).getCurrentThermalStatus();
            } catch (RuntimeException unavailable) {
                // An unavailable status must never appear as Normal.
            }
            int state = severity;
            int counter = charge;
            main.post(() -> {
                if (!running || generation != token) return;
                accept(readings, state, counter);
                main.postDelayed(poll, 2000);
            });
        });
    }

    private void accept(Map<Sensor, Float> readings, int state, int counter) {
        theme();
        if (counter <= 0) {
            capacity.setText(null);
        } else {
            capacity.setText(getContext().getString(R.string.battery_charge_counter_summary,
                    counter / 1000));
        }
        String[] names = getResources().getStringArray(R.array.rr_dash_status);
        if (state >= 0 && state < names.length) {
            status.setVisibility(VISIBLE);
            ChargeUi.dot(status, names[state], state == 0 ? 0xFF60E7A3
                    : state < PowerManager.THERMAL_STATUS_SEVERE ? 0xFFFFCB65 : 0xFFFF7676);
            status.setContentDescription(getContext().getString(R.string.rr_dash_severity, names[state]));
        } else {
            status.setVisibility(GONE);
        }
        long now = SystemClock.elapsedRealtime() / 1000;
        traces.keySet().retainAll(readings.keySet());
        readings.forEach((key, value) -> traces.computeIfAbsent(key,
                k -> new TemperatureTrace()).add(now, value, session));
        if (selected == null && traces.containsKey(preferred)) selected = preferred;
        if (!traces.containsKey(selected)) {
            selected = traces.keySet().stream().filter(s -> s.label() == R.string.rr_dash_battery)
                    .findFirst().orElse(traces.isEmpty() ? null : traces.keySet().iterator().next());
        }
        render();
    }

    private String name(Sensor key) {
        String label = getContext().getString(key.label());
        if (TextUtils.isEmpty(key.name()) || traces.keySet().stream()
                .filter(s -> s.label() == key.label()).count() < 2) return label;
        return getContext().getString(R.string.rr_dash_sensor_name, label, key.name());
    }

    private String temperature(Sensor key) {
        return getContext().getString(R.string.rr_dash_temp, traces.get(key).current());
    }

    private void render() {
        if (selected == null) {
            chips.clear();
            tiles.removeAllViews();
            hideReadings();
            return;
        }
        selectedText.setVisibility(VISIBLE);
        selectedText.setClickable(traces.size() > 1);
        String title = getContext().getString(R.string.rr_dash_choice, name(selected), temperature(selected));
        selectedText.setText(traces.size() > 1 ? getContext().getString(R.string.rr_dash_more, title) : title);
        graph.setVisibility(VISIBLE);
        graph.show(traces.get(selected), SystemClock.elapsedRealtime() / 1000, palette.accent);
        strip.setVisibility(traces.size() > 1 ? VISIBLE : GONE);
        if (!chips.keySet().equals(traces.keySet())) {
            chips.clear();
            tiles.removeAllViews();
            for (Sensor key : traces.keySet()) {
                LinearLayout tile = new LinearLayout(getContext());
                tile.setOrientation(VERTICAL);
                tile.setPadding(dp(10), dp(8), dp(10), dp(8));
                tile.setMinimumHeight(dp(52));
                tile.setFocusable(true);
                TextView label = text(12, 400);
                label.setText(name(key));
                tile.addView(label);
                TextView value = text(15, 700);
                tile.addView(value);
                chips.put(key, value);
                tile.setOnClickListener(v -> select(key));
                LayoutParams lp = new LayoutParams(dp(101), LayoutParams.WRAP_CONTENT, 1);
                if (tiles.getChildCount() > 0) lp.setMarginStart(dp(8));
                tiles.addView(tile, lp);
            }
        }
        chips.forEach((key, value) -> {
            value.setText(temperature(key));
            View tile = (View) value.getParent();
            boolean active = key.equals(selected);
            if (tile.getBackground() == null || tile.isSelected() != active) {
                tile.setSelected(active);
                tile.setBackground(ChargeUi.round(getContext(), active
                        ? ChargeUi.alpha(palette.accent, .32f) : 0x16FFFFFF, 14));
            }
        });
    }

    private void select(Sensor key) {
        if (traces.containsKey(key)) {
            selected = key;
            render();
        }
    }

    private void choose() {
        List<Sensor> keys = new ArrayList<>(traces.keySet());
        String[] labels = new String[keys.size()];
        for (int i = 0; i < labels.length; i++) {
            Sensor key = keys.get(i);
            labels[i] = getContext().getString(R.string.rr_dash_choice, name(key), temperature(key));
        }
        picker = new AlertDialog.Builder(getContext()).setTitle(R.string.rr_dash_sensor)
                .setItems(labels, (d, i) -> select(keys.get(i))).show();
    }
}
