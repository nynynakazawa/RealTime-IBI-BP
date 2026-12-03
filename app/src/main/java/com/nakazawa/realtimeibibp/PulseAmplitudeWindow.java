package com.nakazawa.realtimeibibp;

import java.util.ArrayDeque;

/**
 * Half the peak-to-peak range of the PPG over the last window (2026-12).
 *
 * The placement quality gate used |green - dcGreen| of the current frame, which
 * passes through zero twice in every beat, so with Mode 11 (no legacy estimator
 * amplitude) the 10 s countdown restarted every beat and placement never ended.
 * A window that holds at least one whole beat measures the pulse instead.
 */
final class PulseAmplitudeWindow {
    private static final class Sample {
        final long timeMs;
        final double value;

        Sample(long timeMs, double value) {
            this.timeMs = timeMs;
            this.value = value;
        }
    }

    private final long windowMs;
    private final ArrayDeque<Sample> samples = new ArrayDeque<>();

    PulseAmplitudeWindow(long windowMs) {
        this.windowMs = windowMs;
    }

    /** Adds a sample and returns the amplitude over the window ending at {@code timeMs}. */
    double add(long timeMs, double value) {
        if (!Double.isFinite(value)) {
            return amplitude();
        }
        if (!samples.isEmpty() && timeMs < samples.peekLast().timeMs) {
            samples.clear();  // a new recording or a clock jump
        }
        samples.addLast(new Sample(timeMs, value));
        while (!samples.isEmpty() && timeMs - samples.peekFirst().timeMs > windowMs) {
            samples.removeFirst();
        }
        return amplitude();
    }

    double amplitude() {
        if (samples.size() < 2) {
            return 0.0;
        }
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (Sample sample : samples) {
            min = Math.min(min, sample.value);
            max = Math.max(max, sample.value);
        }
        return (max - min) / 2.0;
    }

    void clear() {
        samples.clear();
    }
}
