// SPDX-License-Identifier: Apache-2.0
package com.resurrection.settings.chargereport;

/** One ambient-light observation per second, independent of the sensor event rate. */
public final class HbmHistory {
    static final int WINDOW = 60;
    private final long[] seconds = new long[WINDOW];
    private final float[] values = new float[WINDOW];
    private final float[] peaks = new float[WINDOW];
    private long now;
    private int next;
    private int count;

    public void clear() {
        next = count = 0;
    }

    // Age samples even when no new sensor event arrived after reopening the page.
    public void advance(long second) {
        if (second < now) clear();
        now = second;
        while (count > 0 && second - time(0) >= WINDOW) count--;
    }

    long now() { return now; }

    public void record(long second, float lux) {
        advance(second);
        if (!Float.isFinite(lux) || lux < 0) return;
        if (count > 0 && second == time(count - 1)) {
            int last = index(count - 1);
            values[last] = lux;
            peaks[last] = Math.max(peaks[last], lux);
            return;
        }
        seconds[next] = second;
        values[next] = peaks[next] = lux;
        next = (next + 1) % WINDOW;
        count++;
    }

    private int index(int i) { return (next + WINDOW - count + i) % WINDOW; }
    int size() { return count; }
    long time(int i) { return seconds[index(i)]; }
    float lux(int i) { return values[index(i)]; }

    float peak() {
        float peak = 0;
        for (int i = 0; i < count; i++) peak = Math.max(peak, peaks[index(i)]);
        return peak;
    }

    float average() {
        double sum = 0;
        for (int i = 0; i < count; i++) sum += lux(i);
        return count == 0 ? Float.NaN : (float) (sum / count);
    }
}
