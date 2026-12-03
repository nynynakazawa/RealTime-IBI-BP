package com.nakazawa.realtimeibibp;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

final class PhaseEventLogger {
    static final long SNAPSHOT_INTERVAL_MS = 1_000L;
    private static final String[] PHASE_NAMES = {"placement", "rest", "cold", "recovery"};

    private final String sessionId;
    private final String recordingId = UUID.randomUUID().toString();
    private final Consumer<String> sink;
    private final boolean snapshotsAfterComplete;
    private long seq;
    private int phaseIndex;
    private long countdownStartMs;
    private long plannedDurationMs;
    private volatile long lastFrameElapsedMs;
    private boolean complete;
    private boolean stopped;

    PhaseEventLogger(String sessionId, long startElapsedMs, boolean snapshotsAfterComplete, Consumer<String> sink) {
        this.sessionId = sessionId;
        this.lastFrameElapsedMs = startElapsedMs;
        this.sink = sink;
        this.snapshotsAfterComplete = snapshotsAfterComplete;
    }

    synchronized void launchAccepted(long timestampMs, TaskSelection task, int appVersionCode, String launchId) {
        sink.accept(launchAck(sessionId, recordingId, ++seq, timestampMs, task, null, appVersionCode, launchId));
    }

    static String launchRejected(String sessionId, long timestampMs, String reason, int appVersionCode, String launchId) {
        return launchAck(sessionId, null, 1, timestampMs, null, reason, appVersionCode, launchId);
    }

    synchronized void phaseChanged(int index, long timestampMs, long durationMs,
                                   boolean placementCountdownRunning) {
        phaseIndex = index;
        plannedDurationMs = durationMs;
        countdownStartMs = index == 0 && !placementCountdownRunning ? 0L : timestampMs;
        sink.accept(phaseEvent("phase_change", timestampMs).append('}').toString());
    }

    synchronized void placementCountdownChanged(long qualityGateStableStartMs) {
        countdownStartMs = qualityGateStableStartMs;
    }

    void frameArrived(long elapsedMs) {
        lastFrameElapsedMs = elapsedMs;
    }

    synchronized void snapshot(long timestampMs, long elapsedMs) {
        if (stopped || (complete && !snapshotsAfterComplete)) {
            return;
        }
        boolean framesStalled = elapsedMs - lastFrameElapsedMs >= SNAPSHOT_INTERVAL_MS;
        sink.accept(phaseEvent("phase_snapshot", timestampMs)
                .append(",\"frames_stalled\":").append(framesStalled).append('}').toString());
    }

    synchronized void protocolCompleted(long timestampMs) {
        if (!complete) {
            complete = true;
            sink.accept(common("protocol_complete", sessionId, recordingId, ++seq, timestampMs)
                    .append('}').toString());
        }
    }

    synchronized boolean isComplete() {
        return complete;
    }

    String recordingId() {
        return recordingId;
    }

    synchronized void stop() {
        stopped = true;
    }

    private StringBuilder phaseEvent(String event, long timestampMs) {
        long elapsed = countdownStartMs == 0L ? 0L : Math.max(0L, timestampMs - countdownStartMs);
        return common(event, sessionId, recordingId, ++seq, timestampMs)
                .append(",\"phase\":").append(quote(PHASE_NAMES[phaseIndex]))
                .append(",\"phase_index\":").append(phaseIndex)
                .append(",\"elapsed_in_phase_ms\":").append(elapsed)
                .append(",\"planned_duration_ms\":").append(plannedDurationMs)
                .append(",\"placement_countdown_running\":").append(phaseIndex == 0 && countdownStartMs != 0L);
    }

    private static String launchAck(String sessionId, String recordingId, long seq,
                                    long timestampMs, TaskSelection task, String reason,
                                    int appVersionCode, String launchId) {
        return common("launch_ack", sessionId, recordingId, seq, timestampMs)
                .append(",\"accepted\":").append(task != null)
                .append(",\"reason\":").append(quote(reason))
                .append(",\"task_type\":").append(quote(task == null ? null : task.kind.type))
                .append(",\"task_source\":").append(quote(task == null ? null : task.source))
                .append(",\"app_version_code\":").append(appVersionCode)
                .append(",\"launch_id\":").append(quote(launchId)).append('}').toString();
    }

    private static StringBuilder common(String event, String sessionId, String recordingId,
                                        long seq, long timestampMs) {
        return new StringBuilder("{\"event\":").append(quote(event))
                .append(",\"session_id\":").append(quote(sessionId))
                .append(",\"recording_id\":").append(quote(recordingId))
                .append(",\"seq\":").append(seq)
                .append(",\"timestamp_ms\":").append(timestampMs);
    }

    // Escape arbitrary intent strings so each event occupies one log line.
    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder json = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c <= 0x1f || Character.isSurrogate(c)) {
                json.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            } else {
                json.append(c);
            }
        }
        return json.append('"').toString();
    }
}
