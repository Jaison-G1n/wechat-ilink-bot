package com.example.ilinkbot.db.model.agent;

import java.time.Instant;

/** 工具步骤快照：参数、结果、耗时、状态与缓存信息，全部脱敏后落库。 */
public record AgentStepSnapshot(
        long snapshotId,
        String taskId,
        String attemptId,
        String parentAttemptId,
        int stepIndex,
        Long userId,
        String conversationId,
        String traceId,
        String toolName,
        String toolVersion,
        String methodSignature,
        String argumentFingerprint,
        String redactedArguments,
        Integer estimatedArgumentTokens,
        String status,
        String resultJson,
        String resultType,
        String resultTypeSignature,
        String resultFingerprint,
        Integer resultSizeBytes,
        Integer estimatedResultTokens,
        boolean cacheEligible,
        boolean cacheHit,
        Long sourceSnapshotId,
        Instant expiresAt,
        Instant startedAt,
        Instant completedAt,
        Long durationMs,
        String errorCode,
        String redactedErrorMessage,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
}
