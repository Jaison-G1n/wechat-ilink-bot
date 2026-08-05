package com.example.ilinkbot.agent;

import java.time.Instant;

/** 一次 Agent 逻辑任务的执行上下文；taskId 稳定、attemptId 每次尝试唯一。 */
public record AgentExecutionContext(
        String taskId,
        String attemptId,
        String parentAttemptId,
        Long userId,
        String conversationId,
        String traceId,
        String retryReason,
        Instant startedAt
) {
}
