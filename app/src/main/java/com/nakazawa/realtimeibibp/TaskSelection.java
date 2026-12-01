package com.nakazawa.realtimeibibp;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.function.IntFunction;

final class TaskSelection {
    static final String TASK_TYPE = "task_type";
    static final String TASK_TEXT = "task_text";
    static final String RECOVERY_TEXT = "recovery_text";
    static final String TASK_TEXT_B64 = "task_text_b64";
    static final String RECOVERY_TEXT_B64 = "recovery_text_b64";
    static final String REST_TEXT = "rest_text";
    static final String REST_TEXT_B64 = "rest_text_b64";
    static final String REQUIRE_IDLE = "require_idle";
    static final String MATCH_SESSION = "match_session";
    static final int MAX_CHARS = 120;

    enum Kind {
        HANDGRIP("handgrip", R.string.task_handgrip_label,
                R.string.task_handgrip_text, R.string.task_handgrip_recovery),
        COLD_PRESSOR("cold_pressor", R.string.task_cold_pressor_label,
                R.string.task_cold_pressor_text, R.string.task_cold_pressor_recovery),
        CUSTOM("custom", R.string.task_custom_label, 0, 0),
        LEGACY("legacy_unspecified", 0, R.string.task_legacy_text, R.string.task_legacy_recovery);

        final String type;
        final int label;
        final int taskText;
        final int recoveryText;

        Kind(String type, int label, int taskText, int recoveryText) {
            this.type = type;
            this.label = label;
            this.taskText = taskText;
            this.recoveryText = recoveryText;
        }

        static Kind selectable(String type) {
            for (Kind kind : values()) {
                if (kind != LEGACY && kind.type.equals(type)) {
                    return kind;
                }
            }
            return null;
        }
    }

    final Kind kind;
    final String taskText;
    final String recoveryText;
    /** Shown during rest. The PC may replace it (2026-12); otherwise the built-in wording. */
    final String restText;
    final String source;

    private TaskSelection(Kind kind, String taskText, String recoveryText, String restText, String source) {
        this.kind = kind;
        this.taskText = taskText;
        this.recoveryText = recoveryText;
        this.restText = restText;
        this.source = source;
    }

    static TaskSelection legacy(IntFunction<String> strings) {
        return builtIn(Kind.LEGACY, "legacy", strings);
    }

    static TaskSelection forApp(Kind kind, String taskText, String recoveryText,
                                IntFunction<String> strings) {
        return kind == Kind.CUSTOM
                ? custom(taskText, recoveryText, "app", strings)
                : builtIn(kind, "app", strings);
    }

    private static TaskSelection builtIn(Kind kind, String source, IntFunction<String> strings) {
        return new TaskSelection(kind, strings.apply(kind.taskText),
                strings.apply(kind.recoveryText), strings.apply(R.string.phase_rest), source);
    }

    private static TaskSelection custom(String taskText, String recoveryText, String source,
                                        IntFunction<String> strings) {
        if (!isValidText(taskText) || !isValidText(recoveryText)) {
            return null;
        }
        return new TaskSelection(Kind.CUSTOM, taskText, recoveryText, strings.apply(R.string.phase_rest), source);
    }

    /** The PC's edited wording replaces only the texts it sent; null keeps the current one. */
    private TaskSelection withTexts(String newTask, String newRecovery, String newRest) {
        return new TaskSelection(kind,
                newTask != null ? newTask : taskText,
                newRecovery != null ? newRecovery : recoveryText,
                newRest != null ? newRest : restText, source);
    }

    static boolean isValidText(String text) {
        return text != null && !text.isEmpty()
                && text.codePointCount(0, text.length()) <= MAX_CHARS
                && text.codePoints().noneMatch(codePoint -> Character.isISOControl(codePoint)
                        || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE));
    }

    static LaunchDecision evaluateLaunch(Map<String, ?> extras, boolean busy,
                                         IntFunction<String> strings) {
        if (busy && Boolean.TRUE.equals(extras.get(REQUIRE_IDLE))) {
            return LaunchDecision.reject("busy");
        }
        if ((extras.containsKey(REQUIRE_IDLE) && !(extras.get(REQUIRE_IDLE) instanceof Boolean))
                || hasWrongStringType(extras, TASK_TYPE)
                || hasWrongStringType(extras, TASK_TEXT_B64)
                || hasWrongStringType(extras, RECOVERY_TEXT_B64)
                || hasWrongStringType(extras, REST_TEXT_B64)) {
            return LaunchDecision.reject("invalid_extras");
        }

        String type = (String) extras.get(TASK_TYPE);
        boolean hasText = extras.containsKey(TASK_TEXT_B64);
        boolean hasRecovery = extras.containsKey(RECOVERY_TEXT_B64);
        boolean hasRest = extras.containsKey(REST_TEXT_B64);
        String taskText;
        String recoveryText;
        String restText;
        try {
            taskText = hasText ? decodeText((String) extras.get(TASK_TEXT_B64)) : null;
            recoveryText = hasRecovery ? decodeText((String) extras.get(RECOVERY_TEXT_B64)) : null;
            restText = hasRest ? decodeText((String) extras.get(REST_TEXT_B64)) : null;
        } catch (IllegalArgumentException | CharacterCodingException e) {
            return LaunchDecision.reject("invalid_extras");
        }

        if (type == null && !hasText && !hasRecovery && !hasRest) {
            return LaunchDecision.accept(legacy(strings));
        }
        Kind kind = Kind.selectable(type);
        if (kind == null || (hasRest && !isValidText(restText))) {
            return LaunchDecision.reject("invalid_task");
        }
        if (kind == Kind.CUSTOM) {
            TaskSelection selection = custom(taskText, recoveryText, "pc", strings);
            return selection == null
                    ? LaunchDecision.reject("invalid_task")
                    : LaunchDecision.accept(selection.withTexts(null, null, restText));
        }
        // Built-in tasks: the experimenter may reword any instruction (2026-12).
        if ((hasText && !isValidText(taskText)) || (hasRecovery && !isValidText(recoveryText))) {
            return LaunchDecision.reject("invalid_task");
        }
        return LaunchDecision.accept(builtIn(kind, "pc", strings).withTexts(taskText, recoveryText, restText));
    }

    private static boolean hasWrongStringType(Map<String, ?> extras, String key) {
        return extras.containsKey(key) && !(extras.get(key) instanceof String);
    }

    private static String decodeText(String encoded) throws CharacterCodingException {
        if (encoded.length() % 4 != 0) {
            throw new IllegalArgumentException("Incomplete base64 input");
        }
        byte[] bytes = Base64.getDecoder().decode(encoded);
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    static final class LaunchDecision {
        final TaskSelection selection;
        final String reason;

        private LaunchDecision(TaskSelection selection, String reason) {
            this.selection = selection;
            this.reason = reason;
        }

        private static LaunchDecision accept(TaskSelection selection) {
            return new LaunchDecision(selection, null);
        }

        private static LaunchDecision reject(String reason) {
            return new LaunchDecision(null, reason);
        }
    }
}
