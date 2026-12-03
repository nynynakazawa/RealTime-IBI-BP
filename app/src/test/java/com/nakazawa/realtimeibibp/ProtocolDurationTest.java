package com.nakazawa.realtimeibibp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ProtocolDurationTest {
    @Test
    public void pcLengthsReplaceTheDefaultsWithinBounds() {
        assertEquals(120_000L, GreenValueAnalyzer.protocolDuration(0L, 120_000L));
        assertEquals(120_000L, GreenValueAnalyzer.protocolDuration(-5L, 120_000L));
        assertEquals(90_000L, GreenValueAnalyzer.protocolDuration(90_000L, 120_000L));
        assertEquals(GreenValueAnalyzer.MAX_PROTOCOL_PHASE_MS,
                GreenValueAnalyzer.protocolDuration(9_000_000L, 120_000L));
    }
}
