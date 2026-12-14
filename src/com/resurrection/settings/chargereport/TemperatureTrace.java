// SPDX-License-Identifier: Apache-2.0
package com.resurrection.settings.chargereport;

import java.util.ArrayDeque;

/** A rolling minute, split into visible sessions. Timestamps are elapsed seconds. */
final class TemperatureTrace {
    static final int WINDOW = 60;
    record Point(long time, float value, long session) {}
    private final ArrayDeque<Point> live = new ArrayDeque<>();

    void add(long now, float value, long session) {
        if (!Float.isFinite(value)) return;
        while (!live.isEmpty() && now - live.peekFirst().time() >= WINDOW) live.removeFirst();
        Point point = new Point(now, value, session);
        if (!live.isEmpty() && live.peekLast().time() == now) live.removeLast();
        live.addLast(point);
    }

    Iterable<Point> samples() { return live; }
    float current() { return live.getLast().value(); }
}
