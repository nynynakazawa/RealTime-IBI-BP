package com.nakazawa.realtimeibibp;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;

final class AutomationSession {
    static final String LAUNCH_ID = "launch_id";
    static final String RECORDING_ID = "recording_id";
    private static final long ACK_WINDOW_MS = 10_000L;

    enum StartAction { START, REPLACE, REJECT_BUSY }

    static String normalizeSessionId(String sessionId, long nowMs) {
        if (sessionId == null || sessionId.trim().isEmpty()) {
            return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date(nowMs));
        }
        String normalized = sessionId.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        // "." and ".." would name the parent folder in the PC_Sync path, not a session.
        return normalized.matches("\\.+") ? normalized.replace('.', '_') : normalized;
    }

    static boolean hasInvalidManagedSessionId(boolean hasLaunchId, Object launchId,
                                              String rawSessionId, String normalizedSessionId) {
        return hasLaunchId && (!(launchId instanceof String)
                || !Objects.equals(rawSessionId, normalizedSessionId));
    }

    static StartAction startAction(boolean requiresAck, boolean requireIdle, boolean recording,
                                   boolean saving, long receivedAtMs, long nowMs) {
        if ((requireIdle && (recording || saving))
                || (requiresAck && ackWindowExpired(receivedAtMs, nowMs))) {
            return StartAction.REJECT_BUSY;
        }
        return recording ? StartAction.REPLACE : StartAction.START;
    }

    static boolean ackWindowExpired(long receivedAtMs, long nowMs) {
        return nowMs - receivedAtMs >= ACK_WINDOW_MS;
    }

    static boolean shouldStop(Object matchSession, boolean recording,
                              String sessionId, String recordingId,
                              Object requestedSessionId, Object requestedRecordingId) {
        return Boolean.FALSE.equals(matchSession)
                || (Boolean.TRUE.equals(matchSession) && recording && recordingId != null
                && sessionId.equals(requestedSessionId) && recordingId.equals(requestedRecordingId));
    }
}
