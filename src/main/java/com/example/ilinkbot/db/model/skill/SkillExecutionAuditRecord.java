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
        Instant finishedAt,
        RoutingMetrics routingMetrics
) {
    /** 路由可观测指标。Token 无法可靠读取时保持 null，不估算。 */
    public record RoutingMetrics(
            String routeStage,
            boolean expectedInputMatched,
            boolean ruleMatched,
            boolean modelCalled,
            String modelName,
            Integer modelLatencyMs,
            long totalLatencyMs,
            Integer inputTokens,
            Integer outputTokens,
            String fallbackTarget,
            String fallbackReason,
            boolean clarificationRequired,
            int routeCandidateCount,
            String finalRouteSource,
            boolean runtimeEnabled,
            String responseStatus
    ) {
        public static RoutingMetrics empty() {
            return new RoutingMetrics("", false, false, false, null, null, 0, null, null,
                    "", "", false, 0, "", true, "");
        }
    }
}
