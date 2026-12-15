// SPDX-License-Identifier: Apache-2.0
package com.resurrection.settings.chargereport;

import java.util.ArrayDeque;

/** Only the selected sensor's window is held in memory. All timestamps are epoch ms. */
final class TemperatureTrace {
    static final long DAY = 86_400_000L;
    static final long[] RANGES = {60_000, 3_600_000, 7_200_000, 21_600_000, 43_200_000, DAY};
    record Point(long time, float value, long session) {}
    record Stats(float low, float mean, float high) {}
    private final ArrayDeque<Point> points = new ArrayDeque<>();

    static long cutoff(long now, long full) {
        return Math.max(now - DAY, full > 0 && full <= now ? full : 0);
    }

    void trim(long start) {
        while (!points.isEmpty() && points.peekFirst().time() < start) points.removeFirst();
    }

    void add(long now, float value, long session) {
        if (!Float.isFinite(value)) return;
        if (!points.isEmpty() && points.peekLast().time() > now) points.clear();
        if (!points.isEmpty() && points.peekLast().time() == now) points.removeLast();
        points.addLast(new Point(now, value, session));
    }

    static boolean connected(Point a, Point b) {
        return a != null && a.session() == b.session() && b.time() - a.time() <= 6000;
    }

    TemperatureTrace snapshot() {
        TemperatureTrace result = new TemperatureTrace();
        result.points.addAll(points);
        return result;
    }

    Iterable<Point> samples() { return points; }
    boolean empty() { return points.isEmpty(); }
    float current() { return points.getLast().value(); }

    Stats stats() {
        float low = current(), high = low;
        double sum = 0;
        for (Point p : points) {
            low = Math.min(low, p.value());
            high = Math.max(high, p.value());
            sum += p.value();
        }
        return new Stats(low, (float) (sum / points.size()), high);
    }
}
