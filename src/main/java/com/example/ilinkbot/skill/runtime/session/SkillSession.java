package com.example.ilinkbot.skill.runtime.session;

import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.MissingField;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** SkillSession 领域对象。collectedParameters 以 JSON 持久化，执行前转为类型化 DTO。 */
public record SkillSession(
        String sessionId,
        long userId,
        String conversationId,
        String skillCode,
        int skillVersion,
        String actionCode,
        SkillSessionState currentState,
        Map<String, Object> collectedParameters,
        List<MissingField> missingFields,
        List<ExpectedInputSchema> expectedInputSchema,
        String lastQuestion,
        String topicSummary,
        Map<String, Object> previewData,
        List<Map<String, Object>> stepOutputs,
        String confirmationId,
        String idempotencyKey,
        int dataVersion,
        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
    public SkillSession {
        collectedParameters = collectedParameters == null ? Map.of() : Map.copyOf(collectedParameters);
        missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
        expectedInputSchema = expectedInputSchema == null ? List.of() : List.copyOf(expectedInputSchema);
        previewData = previewData == null ? Map.of() : Map.copyOf(previewData);
        stepOutputs = stepOutputs == null ? List.of()
                : stepOutputs.stream()
                        .map(item -> (Map<String, Object>) (item == null
                                ? Map.<String, Object>of() : Map.copyOf(item)))
                        .toList();
    }

    public boolean isActive() {
        return currentState == SkillSessionState.ACTIVE;
    }

    public boolean isExpired(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }

    public SkillSession withState(SkillSessionState state, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                state, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, stepOutputs, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt,
                updatedAt, version);
    }

    public SkillSession withActionCode(String value) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, value,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, stepOutputs, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt,
                updatedAt, version);
    }

    public SkillSession withState(SkillSessionState state) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                state, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, stepOutputs, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt,
                updatedAt, version);
    }

    public SkillSession withParameters(Map<String, Object> parameters, List<MissingField> fields,
            String question, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, parameters, fields, expectedInputSchema, question, topicSummary,
                previewData, stepOutputs, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt,
                updatedAt, version);
    }

    public SkillSession withConfirmation(String confirmationId, Map<String, Object> preview, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                preview, stepOutputs, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt,
                updatedAt, version);
    }

    public SkillSession withExecuted(String idempotencyKey, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                SkillSessionState.COMPLETED, collectedParameters, List.of(), expectedInputSchema, lastQuestion,
                topicSummary, Map.of(), stepOutputs, null, idempotencyKey, dataVersion + 1, expiresAt, createdAt,
                updatedAt, version);
    }

    public SkillSession withBumpedVersion(Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, stepOutputs, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt,
                updatedAt, version + 1);
    }

    /** 追加一步完成产物（限量保留最近 10 条），供断点续传与结果缓存复用。 */
    public SkillSession withStepOutput(Map<String, Object> stepOutput, Instant updatedAt) {
        List<Map<String, Object>> outputs = new java.util.ArrayList<>(stepOutputs);
        outputs.add(stepOutput == null ? Map.of() : stepOutput);
        if (outputs.size() > 10) {
            outputs = new java.util.ArrayList<>(outputs.subList(outputs.size() - 10, outputs.size()));
        }
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, List.copyOf(outputs), confirmationId, idempotencyKey, dataVersion, expiresAt,
                createdAt, updatedAt, version);
    }
}
