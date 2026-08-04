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
                previewData, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt, updatedAt, version);
    }

    public SkillSession withActionCode(String value) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, value,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt, updatedAt, version);
    }

    public SkillSession withParameters(Map<String, Object> parameters, List<MissingField> fields,
            String question, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, parameters, fields, expectedInputSchema, question, topicSummary,
                previewData, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt, updatedAt, version);
    }

    public SkillSession withConfirmation(String confirmationId, Map<String, Object> preview, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                preview, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt, updatedAt, version);
    }

    public SkillSession withExecuted(String idempotencyKey, Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                SkillSessionState.COMPLETED, collectedParameters, List.of(), expectedInputSchema, lastQuestion,
                topicSummary, Map.of(), null, idempotencyKey, dataVersion + 1, expiresAt, createdAt, updatedAt, version);
    }

    public SkillSession withBumpedVersion(Instant updatedAt) {
        return new SkillSession(sessionId, userId, conversationId, skillCode, skillVersion, actionCode,
                currentState, collectedParameters, missingFields, expectedInputSchema, lastQuestion, topicSummary,
                previewData, confirmationId, idempotencyKey, dataVersion, expiresAt, createdAt, updatedAt, version + 1);
    }
}
