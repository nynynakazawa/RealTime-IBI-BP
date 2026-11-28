package com.nakazawa.realtimeibibp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

public class PhaseEventLoggerTest {
    private static final Pattern RECORDING_ID = Pattern.compile("\"recording_id\":\"([^\"]+)\"");
    private static final String LAUNCH_ID = "ae19f04a-7e77-45f3-ba52-bc25a18ca450";
    private final List<String> lines = new ArrayList<>();
    private final PhaseEventLogger logger = new PhaseEventLogger("session", 10L, false, lines::add);

    @Test
    public void phasesAndSnapshotsUseOneOrderedRecordingAndExactFields() {
        TaskSelection selection = TaskSelection.evaluateLaunch(
                Map.of(TaskSelection.TASK_TYPE, "handgrip"), false, id -> "text").selection;
        logger.launchAccepted(1000, selection, 2, LAUNCH_ID);
        logger.phaseChanged(0, 1000, 10000, false);
        logger.snapshot(2000, 1010);
        logger.placementCountdownChanged(2200);
        logger.frameArrived(1950);
        logger.snapshot(3000, 2010);
        logger.placementCountdownChanged(0);
        logger.snapshot(4000, 3010);
        logger.phaseChanged(1, 15000, 120000, false);
        logger.phaseChanged(2, 135000, 60000, false);
        logger.phaseChanged(3, 195000, 120000, false);
        logger.protocolCompleted(315000);
        logger.protocolCompleted(315033);
        logger.snapshot(316000, 315010);
        assertTrue(logger.isComplete());

        String id = recordingId(lines.get(0));
        assertEquals(id, UUID.fromString(id).toString());
        assertEquals(List.of(
                common("launch_ack", id, 1, 1000) + ",\"accepted\":true,\"reason\":null,"
                        + "\"task_type\":\"handgrip\",\"task_source\":\"pc\",\"app_version_code\":2,"
                        + "\"launch_id\":\"" + LAUNCH_ID + "\"}",
                common("phase_change", id, 2, 1000) + phase("placement", 0, 0, 10000, false) + "}",
                common("phase_snapshot", id, 3, 2000) + phase("placement", 0, 0, 10000, false)
                        + ",\"frames_stalled\":true}",
                common("phase_snapshot", id, 4, 3000) + phase("placement", 0, 800, 10000, true)
                        + ",\"frames_stalled\":false}",
                common("phase_snapshot", id, 5, 4000) + phase("placement", 0, 0, 10000, false)
                        + ",\"frames_stalled\":true}",
                common("phase_change", id, 6, 15000) + phase("rest", 1, 0, 120000, false) + "}",
                common("phase_change", id, 7, 135000) + phase("cold", 2, 0, 60000, false) + "}",
                common("phase_change", id, 8, 195000) + phase("recovery", 3, 0, 120000, false) + "}",
                common("protocol_complete", id, 9, 315000) + "}"), lines);
    }

    @Test
    public void aNewRecordingHasANewUuidAndStartsAtOne() {
        logger.phaseChanged(0, 1000, 10000, false);
        logger.stop();
        logger.snapshot(2000, 1010);
        assertFalse(logger.isComplete());

        PhaseEventLogger next = new PhaseEventLogger("session", 20L, false, lines::add);
        next.phaseChanged(0, 2000, 3000, true);
        next.snapshot(3000, 1020);
        String nextId = recordingId(lines.get(1));
        assertNotEquals(recordingId(lines.get(0)), nextId);
        assertEquals(common("phase_change", nextId, 1, 2000)
                + phase("placement", 0, 0, 3000, true) + "}", lines.get(1));
        assertEquals(common("phase_snapshot", nextId, 2, 3000)
                + phase("placement", 0, 1000, 3000, true) + ",\"frames_stalled\":true}", lines.get(2));
    }

    @Test
    public void rejectedLaunchEchoesLaunchIdAndHasNullRecording() {
        assertEquals("{\"event\":\"launch_ack\",\"session_id\":\"id\\\"\\\\\\u000a\",\"recording_id\":null,"
                        + "\"seq\":1,\"timestamp_ms\":1000,\"accepted\":false,\"reason\":\"busy\","
                        + "\"task_type\":null,\"task_source\":null,\"app_version_code\":2,"
                        + "\"launch_id\":\"" + LAUNCH_ID + "\"}",
                PhaseEventLogger.launchRejected("id\"\\\n", 1000, "busy", 2, LAUNCH_ID));
    }

    @Test
    public void forcedNoAutoStopSnapshotsContinueThroughProtocolCompletionUntilStopped() {
        PhaseEventLogger forced = new PhaseEventLogger("session", 10L, true, lines::add);
        forced.phaseChanged(3, 5000, 3000, false);
        forced.protocolCompleted(8000);
        forced.protocolCompleted(8010);
        forced.frameArrived(8100);
        forced.snapshot(8500, 8500);
        forced.snapshot(9500, 9500);
        forced.stop();
        forced.snapshot(10500, 10500);

        String id = forced.recordingId();
        assertEquals(List.of(
                common("phase_change", id, 1, 5000) + phase("recovery", 3, 0, 3000, false) + "}",
                common("protocol_complete", id, 2, 8000) + "}",
                common("phase_snapshot", id, 3, 8500) + phase("recovery", 3, 3500, 3000, false)
                        + ",\"frames_stalled\":false}",
                common("phase_snapshot", id, 4, 9500) + phase("recovery", 3, 4500, 3000, false)
                        + ",\"frames_stalled\":true}"), lines);
    }

    private static String recordingId(String line) {
        Matcher matcher = RECORDING_ID.matcher(line);
        assertTrue(matcher.find());
        return matcher.group(1);
    }

    private static String common(String event, String id, int seq, int timestamp) {
        return "{\"event\":\"" + event + "\",\"session_id\":\"session\",\"recording_id\":\"" + id
                + "\",\"seq\":" + seq + ",\"timestamp_ms\":" + timestamp;
    }

    private static String phase(String name, int index, int elapsed, int duration, boolean placement) {
        return ",\"phase\":\"" + name + "\",\"phase_index\":" + index + ",\"elapsed_in_phase_ms\":" + elapsed
                + ",\"planned_duration_ms\":" + duration + ",\"placement_countdown_running\":" + placement;
    }
}
