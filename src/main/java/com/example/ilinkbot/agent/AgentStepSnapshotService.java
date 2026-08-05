package com.example.ilinkbot.agent;

import com.example.ilinkbot.config.AgentStepCacheProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.model.agent.AgentStepSnapshot;
import com.example.ilinkbot.db.repository.agent.AgentStepSnapshotRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 工具步骤快照服务：记录与缓存读取；任何失败都不得阻断业务。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentStepSnapshotService {

    private final AgentStepSnapshotRepository repository;
    private final ClockProvider clockProvider;
    private final AgentStepCacheProperties properties;

    public long begin(AgentExecutionContext context, String toolName, String toolVersion,
            String methodSignature, String fingerprint, String redactedArguments,
            Integer estimatedArgumentTokens, int stepIndex) {
        try {
            Instant now = clockProvider.now();
            return repository.insert(new AgentStepSnapshot(
                    0, context == null ? "no-task" : context.taskId(),
                    context == null ? "no-attempt" : context.attemptId(),
                    context == null ? null : context.parentAttemptId(),
                    stepIndex,
                    context == null ? null : context.userId(),
                    context == null ? null : context.conversationId(),
                    context == null ? null : context.traceId(),
                    toolName, toolVersion, methodSignature, fingerprint, redactedArguments,
                    estimatedArgumentTokens,
                    AgentStepStatus.PENDING.name(),
                    null, "", "", null, null, null, false, false, null, null,
                    now, null, null, null, "", now, now, 0));
        } catch (RuntimeException exception) {
            log.warn("agent step snapshot begin failed tool={} exceptionType={}",
                    toolName, exception.getClass().getSimpleName());
            return -1;
        }
    }

    public void complete(long snapshotId, AgentStepStatus status, String resultJson, String resultType,
            String resultTypeSignature, String resultFingerprint, Integer resultSizeBytes,
            Integer estimatedResultTokens, boolean cacheEligible, boolean cacheHit,
            Long sourceSnapshotId, Instant expiresAt, Long durationMs, String errorCode,
            String redactedErrorMessage) {
        if (snapshotId < 0) {
            return;
        }
        try {
            Instant now = clockProvider.now();
            repository.complete(new AgentStepSnapshot(
                    snapshotId, "", "", null, 0, null, "", "", "", "", "", "", "",
                    null, status.name(), resultJson, resultType, resultTypeSignature, resultFingerprint,
                    resultSizeBytes, estimatedResultTokens, cacheEligible, cacheHit, sourceSnapshotId,
                    expiresAt, now.minusSeconds(1), now, durationMs, errorCode, redactedErrorMessage,
                    now, now, 0));
        } catch (RuntimeException exception) {
            log.warn("agent step snapshot complete failed snapshotId={} exceptionType={}",
                    snapshotId, exception.getClass().getSimpleName());
        }
    }

    public Optional<AgentStepSnapshot> findCacheCandidate(String toolName, String fingerprint,
            Long userId, long ttlSeconds) {
        try {
            return repository.findCacheCandidate(toolName, fingerprint, userId,
                    clockProvider.now().minusSeconds(ttlSeconds), 1);
        } catch (RuntimeException exception) {
            log.warn("agent step cache lookup failed tool={} exceptionType={}",
                    toolName, exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 有限等待：同键正在执行时轮询，超时后返回 false（允许真实调用）。 */
    public boolean waitForRunning(String toolName, String fingerprint, Long userId) {
        if (userId == null) {
            return false;
        }
        long waitedMs = 0;
        long maxWaitMs = properties.getSingleFlightWait().toMillis();
        Instant notBefore = clockProvider.now().minusSeconds(60);
        while (waitedMs < maxWaitMs) {
            try {
                Optional<AgentStepSnapshot> running = repository.findRunning(
                        toolName, fingerprint, userId, notBefore);
                if (running.isEmpty()) {
                    return false;
                }
            } catch (RuntimeException exception) {
                return false;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return false;
            }
            waitedMs += 200;
        }
        return true;
    }

    public void invalidateByTools(Long userId, List<String> readToolNames) {
        try {
            repository.expireByTools(userId, readToolNames);
        } catch (RuntimeException exception) {
            log.warn("agent step cache invalidation failed exceptionType={}",
                    exception.getClass().getSimpleName());
        }
    }

    public List<AgentStepSnapshot> recent(Long userId, int limit) {
        try {
            return repository.findRecent(userId, limit);
        } catch (RuntimeException exception) {
            return List.of();
        }
    }
}
