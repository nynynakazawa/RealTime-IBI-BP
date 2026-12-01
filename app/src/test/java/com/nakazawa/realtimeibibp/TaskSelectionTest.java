package com.nakazawa.realtimeibibp;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static com.nakazawa.realtimeibibp.TaskSelection.RECOVERY_TEXT_B64;
import static com.nakazawa.realtimeibibp.TaskSelection.REQUIRE_IDLE;
import static com.nakazawa.realtimeibibp.TaskSelection.TASK_TEXT_B64;
import static com.nakazawa.realtimeibibp.TaskSelection.TASK_TYPE;
import static org.junit.Assert.*;

public class TaskSelectionTest {
    @Test
    public void legacyAndBuiltInLaunchesResolveTheirOwnInstructions() {
        TaskSelection legacy = decide(Map.of(), false).selection;
        assertEquals("legacy_unspecified", legacy.kind.type);
        assertEquals("legacy", legacy.source);
        assertEquals(resource(R.string.task_legacy_text), legacy.taskText);
        assertEquals(resource(R.string.task_legacy_recovery), legacy.recoveryText);
        assertEquals("legacy", decide(Map.of(REQUIRE_IDLE, true), false).selection.source);

        TaskSelection handgrip = decide(Map.of(TASK_TYPE, "handgrip"), false).selection;
        assertEquals(TaskSelection.Kind.HANDGRIP, handgrip.kind);
        assertEquals("pc", handgrip.source);
        assertEquals(resource(R.string.task_handgrip_text), handgrip.taskText);

        TaskSelection cold = decide(Map.of(TASK_TYPE, "cold_pressor"), false).selection;
        assertEquals(resource(R.string.task_cold_pressor_recovery), cold.recoveryText);

        TaskSelection app = TaskSelection.forApp(TaskSelection.Kind.COLD_PRESSOR,
                null, null, TaskSelectionTest::resource);
        assertEquals("app", app.source);
        assertEquals(cold.taskText, app.taskText);
    }

    @Test
    public void builtInTasksAcceptRewordedInstructionsFromThePc() {
        TaskSelection edited = decide(Map.of(TASK_TYPE, "handgrip",
                TASK_TEXT_B64, encoded("強く握ってください"),
                TaskSelection.REST_TEXT_B64, encoded("目を閉じて休んでください")), false).selection;
        assertEquals(TaskSelection.Kind.HANDGRIP, edited.kind);
        assertEquals("強く握ってください", edited.taskText);
        assertEquals(resource(R.string.task_handgrip_recovery), edited.recoveryText);
        assertEquals("目を閉じて休んでください", edited.restText);

        TaskSelection plain = decide(Map.of(TASK_TYPE, "cold_pressor"), false).selection;
        assertEquals(resource(R.string.phase_rest), plain.restText);
        assertRejected("invalid_task", Map.of(TASK_TYPE, "handgrip",
                TaskSelection.REST_TEXT_B64, encoded("休".repeat(121))), false);
    }

    @Test
    public void customAcceptsUtf8AndCountsUnicodeCodePoints() {
        String text = "握る💪".repeat(40);
        assertTrue(text.length() > 120);
        TaskSelection.LaunchDecision decision = decide(customExtras(text, "力を抜く"), false);
        assertNull(decision.reason);
        assertEquals(text, decision.selection.taskText);
        assertEquals("力を抜く", decision.selection.recoveryText);
        assertEquals("pc", decision.selection.source);

        TaskSelection app = TaskSelection.forApp(TaskSelection.Kind.CUSTOM,
                "握", "休", TaskSelectionTest::resource);
        assertEquals("app", app.source);
        assertEquals("握", app.taskText);
    }

    @Test
    public void invalidTaskCoversMissingForbiddenAndInvalidText() {
        assertRejected("invalid_task", Map.of(TASK_TYPE, "unknown"), false);
        assertRejected("invalid_task", Map.of(TASK_TYPE, "legacy_unspecified"), false);
        assertRejected("invalid_task", Map.of(TASK_TYPE, "custom", TASK_TEXT_B64, encoded("握る")), false);
        assertRejected("invalid_task", Map.of(TASK_TYPE, "handgrip", TASK_TEXT_B64, encoded("")), false);
        assertRejected("invalid_task", Map.of(RECOVERY_TEXT_B64, encoded("休む")), false);
        assertRejected("invalid_task", customExtras("", "休む"), false);
        assertRejected("invalid_task", customExtras("握".repeat(121), "休む"), false);
        assertRejected("invalid_task", customExtras("握る", "💪".repeat(121)), false);
        assertRejected("invalid_task", customExtras("握\u0000る", "休む"), false);
        assertRejected("invalid_task", customExtras("握る", "休\u0085む"), false);
        assertFalse(TaskSelection.isValidText("\uD800"));
        assertNull(TaskSelection.forApp(TaskSelection.Kind.CUSTOM,
                "握る", "休む\n", TaskSelectionTest::resource));
    }

    @Test
    public void invalidExtrasCoversBase64Utf8AndExtraTypes() {
        assertRejected("invalid_extras", Map.of(TASK_TYPE, 3), false);
        assertRejected("invalid_extras", Map.of(TASK_TYPE, "custom", RECOVERY_TEXT_B64, true), false);
        assertRejected("invalid_extras", Map.of(REQUIRE_IDLE, "true"), true);
        Map<String, Object> explicitNull = new HashMap<>();
        explicitNull.put(TASK_TYPE, null);
        assertRejected("invalid_extras", explicitNull, false);
        for (String invalid : new String[] {"####", "YQ", "YQ=\n", "/w=="}) {
            Map<String, String> extras = Map.of(TASK_TYPE, "custom",
                    TASK_TEXT_B64, invalid, RECOVERY_TEXT_B64, encoded("休む"));
            assertRejected("invalid_extras", extras, false);
        }
    }

    @Test
    public void requireIdleRejectsBusyButReplacementRemainsAllowed() {
        assertRejected("busy", Map.of(REQUIRE_IDLE, true, TASK_TYPE, "handgrip"), true);
        assertRejected("busy", Map.of(REQUIRE_IDLE, true, TASK_TYPE, "unknown"), true);
        assertNull(decide(Map.of(REQUIRE_IDLE, false, TASK_TYPE, "handgrip"), true).reason);
        assertNull(decide(Map.of(TASK_TYPE, "handgrip"), true).reason);
        assertNull(decide(Map.of(), true).reason);
    }

    private static void assertRejected(String reason, Map<String, ?> extras, boolean busy) {
        TaskSelection.LaunchDecision decision = decide(extras, busy);
        assertEquals(reason, decision.reason);
        assertNull(decision.selection);
    }

    private static TaskSelection.LaunchDecision decide(Map<String, ?> extras, boolean busy) {
        return TaskSelection.evaluateLaunch(extras, busy, TaskSelectionTest::resource);
    }

    private static Map<String, String> customExtras(String task, String recovery) {
        return Map.of(TASK_TYPE, "custom", TASK_TEXT_B64, encoded(task),
                RECOVERY_TEXT_B64, encoded(recovery));
    }

    private static String encoded(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String resource(int id) {
        return "resource " + id;
    }
}
