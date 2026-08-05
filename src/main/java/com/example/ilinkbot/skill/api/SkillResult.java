package com.example.ilinkbot.skill.api;

import com.example.ilinkbot.routing.MissingField;
import java.util.List;

/** 统一 Skill 执行结果。 */
public record SkillResult<R>(
        String skillCode,
        int skillVersion,
        String actionCode,
        SkillStatus status,
        R structuredData,
        List<MissingField> missingFields,
        ActionPreview preview,
        ConfirmationRequest confirmation,
        List<NextAction> nextActions,
        String userMessage,
        String errorCode,
        String errorMessage,
        String traceId
) {

    public static <R> SkillResult<R> success(
            String skillCode, int skillVersion, String actionCode, R data, String userMessage, String traceId) {
        return new SkillResult<>(skillCode, skillVersion, actionCode, SkillStatus.SUCCEEDED, data,
                List.of(), null, null, List.of(), userMessage, null, null, traceId);
    }

    public static <R> SkillResult<R> needsInput(
            String skillCode, int skillVersion, String actionCode, List<MissingField> missingFields,
            String userMessage, String traceId) {
        return new SkillResult<>(skillCode, skillVersion, actionCode, SkillStatus.NEEDS_INPUT, null,
                missingFields == null ? List.of() : missingFields, null, null, List.of(),
                userMessage, null, null, traceId);
    }

    public static <R> SkillResult<R> needsConfirmation(
            String skillCode, int skillVersion, String actionCode, ActionPreview preview,
            ConfirmationRequest confirmation, String userMessage, String traceId) {
        return new SkillResult<>(skillCode, skillVersion, actionCode, SkillStatus.NEEDS_CONFIRMATION, null,
                List.of(), preview, confirmation, List.of(), userMessage, null, null, traceId);
    }

    public static <R> SkillResult<R> failure(
            String skillCode, int skillVersion, String actionCode,
            String errorCode, String errorMessage, String traceId) {
        return failure(skillCode, skillVersion, actionCode, null, errorCode, errorMessage, traceId);
    }

    public static <R> SkillResult<R> failure(
            String skillCode, int skillVersion, String actionCode,
            String userMessage, String errorCode, String errorMessage, String traceId) {
        return new SkillResult<>(skillCode, skillVersion, actionCode, SkillStatus.FAILED, null,
                List.of(), null, null, List.of(), userMessage, errorCode, errorMessage, traceId);
    }

    public static <R> SkillResult<R> cancelled(
            String skillCode, int skillVersion, String actionCode, String userMessage, String traceId) {
        return new SkillResult<>(skillCode, skillVersion, actionCode, SkillStatus.CANCELLED, null,
                List.of(), null, null, List.of(), userMessage, null, null, traceId);
    }
}
