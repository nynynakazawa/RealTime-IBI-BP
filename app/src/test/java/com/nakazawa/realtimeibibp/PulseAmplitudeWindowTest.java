package com.nakazawa.realtimeibibp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PulseAmplitudeWindowTest {
    @Test
    public void aSteadyPulseKeepsItsAmplitudeThroughEveryPhaseOfTheBeat() {
        PulseAmplitudeWindow window = new PulseAmplitudeWindow(1_500L);
        double lowest = Double.POSITIVE_INFINITY;
        // 70 bpm sine of amplitude 3 sampled at 30 fps for 5 s
        for (int i = 0; i < 150; i++) {
            long t = i * 1000L / 30L;
            double value = 3.0 * Math.sin(2 * Math.PI * t / 857.0);
            double amplitude = window.add(t, value);
            if (t >= 1_000L) {
                lowest = Math.min(lowest, amplitude);
            }
        }
        // |value - mean| touches 0 twice per beat; the window amplitude never does.
        assertTrue("window amplitude dipped to " + lowest, lowest > 2.5);
    }

    @Test
    public void oldSamplesLeaveTheWindowAndAClockJumpStartsOver() {
        PulseAmplitudeWindow window = new PulseAmplitudeWindow(1_000L);
        window.add(0L, 10.0);
        window.add(500L, 0.0);
        assertEquals(5.0, window.amplitude(), 1e-9);
        assertEquals(0.0, window.add(2_000L, 1.0), 1e-9);  // the two old samples dropped out
        assertEquals(0.5, window.add(2_100L, 0.0), 1e-9);
        window.add(100L, 7.0);  // time went backwards: a new recording
        assertEquals(0.0, window.amplitude(), 1e-9);
    }
}
