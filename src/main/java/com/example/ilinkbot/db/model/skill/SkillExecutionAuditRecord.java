package com.example.ilinkbot.db.model.skill;

import java.time.Instant;

public record SkillExecutionAuditRecord(
        long id,
        String traceId,
        String requestId,
        long userId,
        String conversationId,
        String originalText,
        String routeType,
        String routeDecision,
        String relation,
        String routeReasonCodes,
        String skillCode,
        int skillVersion,
        String actionCode,
        String riskLevel,
        String extractedParameters,
        String missingFields,
        String sessionState,
        String previewSummary,
        boolean confirmationRequired,
        String confirmationResult,
        String calledServices,
        String idempotencyKey,
        String executionResult,
        String errorCode,
        String errorMessage,
        Instant startedAt,
        Instant finishedAt
) {
}
