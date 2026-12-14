/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.chargereport;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.settings.R;

import java.text.NumberFormat;

/** Live sunlight card using Remixer's Charge reports palette, stage and metric tiles. */
public final class HbmChartView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private ChargeUi.Palette palette;
    private int accentSeed;
    private final DashPathEffect dash;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private final TextView[] values = new TextView[3];
    private final String[] ticks = new String[4];
    private LinearGradient fill;
    private HbmHistory history;
    private int target;
    private float top;
    private String maxLabel;
    private TextView effectiveView, readingView, statusView, targetView;
    private View badge;
    private int previousPeak = -2, previousAverage = -2, previousStatus;
    private static void update(TextView view, String value) {
        if (!android.text.TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    public HbmChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        palette = new ChargeUi.Palette(context);
        accentSeed = context.getColor(android.R.color.system_accent1_500);
        dash = new DashPathEffect(new float[]{dp(4), dp(3)}, 0);
        paint.setTextSize(dp(11));
        for (int i = 0; i < 3; i++) ticks[i] = context.getString(R.string.rr_hbm_ago, 60 - 20 * i);
        ticks[3] = context.getString(R.string.rr_hbm_now);
    }

    private float dp(float value) { return ChargeUi.dp(getContext(), value); }

    private void prepare(View root) {
        Context context = getContext();
        root.findViewById(R.id.hbm_stage).setBackground(ChargeUi.stage(context, palette));
        TextView liveBadge = root.findViewById(R.id.hbm_stage_badge);
        badge = liveBadge;
        effectiveView = root.findViewById(R.id.hbm_stage_effective);
        readingView = root.findViewById(R.id.hbm_stage_lux);
        statusView = root.findViewById(R.id.hbm_stage_sub);
        targetView = root.findViewById(R.id.hbm_stage_target);
        previousPeak = previousAverage = -2;
        previousStatus = 0;
        target = -1;
        badge.setBackground(ChargeUi.outline(context, 0x4DFFFFFF, 12));
        ChargeUi.dot(liveBadge, context.getString(R.string.rr_hbm_live_badge), 0xFF60E7A3);
        LinearLayout row = root.findViewById(R.id.hbm_stage_tiles);
        ChargeUi.tiles(row, new String[]{context.getString(R.string.rr_hbm_peak),
                context.getString(R.string.rr_hbm_average),
                context.getString(R.string.rr_hbm_brightness)}, new String[]{"", "", ""},
                0x16FFFFFF, 0xCCFFFFFF, 0xFFFFFFFF, 15, 9);
        // Keep the existing tiles across sensor updates.
        for (int i = 0; i < values.length; i++) {
            values[i] = (TextView) ((LinearLayout) row.getChildAt(i)).getChildAt(1);
        }
    }

    public void bind(View root, HbmHistory samples, int threshold, String reading,
            int status, String brightness, boolean live, String effective) {
        int seed = getContext().getColor(android.R.color.system_accent1_500);
        boolean changed = seed != accentSeed;
        if (changed) {
            accentSeed = seed;
            palette = new ChargeUi.Palette(getContext());
            updateFill(getHeight());
        }
        if (history == null || changed) prepare(root);
        history = samples;
        Context context = getContext();
        boolean hasSamples = history.size() > 0;
        update(effectiveView, effective);
        badge.setVisibility(live ? VISIBLE : GONE);
        update(readingView, reading);
        if (status != previousStatus) {
            statusView.setText(status);
            previousStatus = status;
        }
        if (target != threshold) {
            target = threshold;
            targetView.setText(context.getString(R.string.rr_hbm_target, target));
        }
        float peak = history.peak();
        int max = hasSamples ? Math.round(peak) : -1;
        int avg = hasSamples ? Math.round(history.average()) : -1;
        if (max != previousPeak) {
            values[0].setText(hasSamples ? context.getString(R.string.rr_hbm_lux, max) : "—");
            previousPeak = max;
        }
        if (avg != previousAverage) {
            values[1].setText(hasSamples ? context.getString(R.string.rr_hbm_lux, avg) : "—");
            previousAverage = avg;
        }
        update(values[2], brightness);
        float limit = (float) Math.ceil(Math.max(target, peak) * 1.1 / 1000) * 1000;
        if (limit != top || maxLabel == null) {
            top = limit;
            maxLabel = numbers.format(top);
        }
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        updateFill(h);
    }

    private void updateFill(int h) {
        fill = new LinearGradient(0, 0, 0, Math.max(h, 1), ChargeUi.alpha(palette.accent, .4f),
                ChargeUi.alpha(palette.accent, 0), Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (history == null) return;
        float left = paint.measureText(maxLabel) + dp(6);
        float right = getWidth() - dp(5);
        float bottom = getHeight() - dp(22);
        float height = bottom - dp(8);
        if (right <= left || height <= 0) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCCFFFFFF);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(maxLabel, left - dp(6), dp(12), paint);
        canvas.drawText(numbers.format(0), left - dp(6), bottom, paint);
        for (int i = 0; i < ticks.length; i++) {
            if ((right - left) < dp(200) && i > 0 && i < 3) continue;
            paint.setTextAlign(i == 3 ? Paint.Align.RIGHT : i == 0
                    ? Paint.Align.LEFT : Paint.Align.CENTER);
            canvas.drawText(ticks[i], left + (right - left) * i / 3, getHeight() - dp(4), paint);
        }
        paint.setStrokeWidth(dp(1));
        paint.setColor(0x35FFFFFF);
        for (int i = 0; i <= 4; i++) {
            float y = bottom - height * i / 4;
            canvas.drawLine(left, y, right, y, paint);
        }
        float thresholdY = bottom - height * target / top;
        paint.setColor(0xCCFFFFFF);
        paint.setPathEffect(dash);
        canvas.drawLine(left, thresholdY, right, thresholdY, paint);
        paint.setPathEffect(null);
        int n = history.size();
        if (n == 0) return;
        // Draw each continuous run separately. Time away from the page is blank.
        paint.setStrokeWidth(dp(2));
        paint.setStrokeJoin(Paint.Join.ROUND);
        float first = left;
        for (int i = 0; i < n; i++) {
            float x = right - (right - left) * (history.now() - history.time(i)) / HbmHistory.WINDOW;
            float y = bottom - height * history.lux(i) / top;
            if (i == 0 || history.time(i) - history.time(i - 1) > 1) {
                first = x;
                line.rewind();
                line.moveTo(x, y);
            } else {
                line.lineTo(x, y);
            }
            if (i + 1 < n && history.time(i + 1) == history.time(i) + 1) continue;
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(palette.accent);
            canvas.drawPath(line, paint);
            line.lineTo(x, bottom);
            line.lineTo(first, bottom);
            line.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(fill);
            canvas.drawPath(line, paint);
            paint.setShader(null);
            canvas.drawCircle(x, y, dp(3), paint);
            if (history.time(i) == history.now()) {
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, y, dp(2), paint);
            }
        }
    }
}
