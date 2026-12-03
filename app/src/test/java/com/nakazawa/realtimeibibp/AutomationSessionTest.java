package com.nakazawa.realtimeibibp;

import org.junit.Test;

import static com.nakazawa.realtimeibibp.AutomationSession.StartAction.*;
import static org.junit.Assert.*;

public class AutomationSessionTest {
    private static final String LAUNCH_ID = "ae19f04a-7e77-45f3-ba52-bc25a18ca450";
    private static final String SESSION_ID = "subject01_20261126_1";
    private static final long RECEIVED_MS = 1_000L;

    @Test
    public void legacyStartReplacesDuringCaptureAndStartsDuringSaveWithoutWaiting() {
        assertEquals(REPLACE, action(false, false, true, false, 1_001));
        assertEquals(START, action(false, false, false, true, 1_001));
        assertEquals(REPLACE, action(false, false, true, true, 60_000));
    }

    @Test
    public void managedStartCanOnlyStartBeforeDeadlineAndRequireIdleNeverPreempts() {
        assertEquals(REPLACE, action(true, false, true, true, 10_999));
        assertEquals(START, action(true, false, false, true, 10_999));
        assertEquals(REJECT_BUSY, action(true, false, false, false, 11_000));
        assertEquals(REJECT_BUSY, action(true, false, true, true, 11_001));
        assertEquals(REJECT_BUSY, action(true, true, true, false, 1_001));
        assertEquals(REJECT_BUSY, action(true, true, false, true, 1_001));
        assertEquals(START, action(true, true, false, false, 1_001));
    }

    @Test
    public void launchWithIdRejectsAnySessionIdChangedByNormalization() {
        assertFalse(invalidSessionId(true, LAUNCH_ID, SESSION_ID));
        for (String id : new String[] {" " + SESSION_ID, "subject/01", "", null, ".", ".."}) {
            assertTrue(invalidSessionId(true, LAUNCH_ID, id));
            assertFalse(invalidSessionId(false, null, id));
        }
        assertTrue(invalidSessionId(true, Boolean.TRUE, SESSION_ID));
        assertEquals("subject_01", AutomationSession.normalizeSessionId("subject/01", 0L));
    }

    @Test
    public void matchedStopRequiresBothActiveIdsAndLegacyStopRemainsUnscoped() {
        PhaseEventLogger acknowledged = new PhaseEventLogger(SESSION_ID, 10L, false, line -> {});
        PhaseEventLogger replacement = new PhaseEventLogger(SESSION_ID, 20L, false, line -> {});
        String firstId = acknowledged.recordingId();
        String secondId = replacement.recordingId();
        assertTrue(AutomationSession.shouldStop(true, true, SESSION_ID, firstId, SESSION_ID, firstId));
        assertFalse(AutomationSession.shouldStop(true, false, SESSION_ID, firstId, SESSION_ID, firstId));
        assertFalse(AutomationSession.shouldStop(true, true, SESSION_ID, secondId, SESSION_ID, firstId));
        assertFalse(AutomationSession.shouldStop(true, true, SESSION_ID, secondId, "other", secondId));
        assertFalse(AutomationSession.shouldStop(true, true, SESSION_ID, secondId, SESSION_ID, null));
        assertFalse(AutomationSession.shouldStop(true, true, SESSION_ID, secondId, SESSION_ID, 123));
        assertFalse(AutomationSession.shouldStop("true", true, SESSION_ID, secondId, SESSION_ID, secondId));
        assertTrue(AutomationSession.shouldStop(false, true, SESSION_ID, secondId, null, null));
    }

    private static AutomationSession.StartAction action(boolean ack, boolean requireIdle, boolean recording,
                                                        boolean saving, long nowMs) {
        return AutomationSession.startAction(ack, requireIdle, recording, saving, RECEIVED_MS, nowMs);
    }

    private static boolean invalidSessionId(boolean hasLaunchId, Object launchId, String raw) {
        return AutomationSession.hasInvalidManagedSessionId(hasLaunchId, launchId, raw,
                AutomationSession.normalizeSessionId(raw, 0L));
    }
}
