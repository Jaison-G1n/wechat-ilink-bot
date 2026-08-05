package com.example.ilinkbot.agent;

import com.example.ilinkbot.config.AgentStepCacheProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.model.agent.AgentStepSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.reactivestreams.Publisher;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

/**
 * 工具步骤快照切面：记录每次 @Tool 调用（脱敏参数、结果、耗时、状态），
 * 对只读白名单内的工具做结果缓存复用；快照/缓存故障一律降级为真实调用，不影响业务。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class AgentToolSnapshotAspect {

    private static final String TOOL_VERSION = "1";
    private static final String DATA_VERSION = "1";

    private final AgentStepSnapshotService snapshotService;
    private final ToolCachePolicyRegistry cachePolicyRegistry;
    private final ToolFingerprintService fingerprintService;
    private final ToolArgumentCanonicalizer canonicalizer;
    private final ToolArgumentRedactor redactor;
    private final ToolCacheInvalidationService invalidationService;
    private final AgentStepCacheProperties properties;
    private final ClockProvider clockProvider;
    private final ObjectMapper objectMapper;

    @Around("@annotation(org.springframework.ai.tool.annotation.Tool)")
    public Object aroundToolCall(ProceedingJoinPoint joinPoint) throws Throwable {
        return doAround(joinPoint);
    }

    private Object doAround(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Tool tool = method.getAnnotation(Tool.class);
        String toolName = tool.name();
        AgentExecutionContext context = AgentExecutionContextHolder.get();
        Long userId = context == null ? null : context.userId();
        Object[] args = joinPoint.getArgs();
        String canonical = canonicalizer.canonicalize(args);
        String redactedArguments = redactor.redact(canonical);
        String fingerprint = fingerprintService.fingerprint(userId, toolName, TOOL_VERSION, canonical, DATA_VERSION);
        ToolCachePolicy policy = cachePolicyRegistry.policyFor(toolName);

        if (properties.isEnabled() && policy.eligible() && userId != null && cacheable(method)) {
            Optional<Object> cached = tryCacheHit(
                    joinPoint, toolName, fingerprint, userId, policy, redactedArguments, method, signature);
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        long snapshotId = snapshotService.begin(context, toolName, TOOL_VERSION,
                signature.toLongString(), fingerprint, redactedArguments, estimateTokens(canonical), 0);
        long startedAt = System.nanoTime();
        try {
            Object result = joinPoint.proceed();
            long durationMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            String resultJson = null;
            String resultType = "";
            String resultTypeSignature = "";
            String resultFingerprint = null;
            Integer resultSizeBytes = null;
            Integer estimatedResultTokens = null;
            boolean cacheEligible = false;
            if (result != null && cacheable(method)) {
                try {
                    resultJson = objectMapper.writeValueAsString(result);
                    resultSizeBytes = resultJson.getBytes(StandardCharsets.UTF_8).length;
                    estimatedResultTokens = estimateTokens(resultJson);
                    resultType = result.getClass().getName();
                    resultTypeSignature = method.getGenericReturnType().getTypeName();
                    resultFingerprint = fingerprintService.contentHash(resultJson);
                    cacheEligible = policy.eligible()
                            && resultSizeBytes <= properties.getMaxInlineResultBytes();
                } catch (RuntimeException serializationFailure) {
                    cacheEligible = false;
                    log.debug("agent step result serialization failed tool={}", toolName);
                }
            }
            Instant expiresAt = cacheEligible
                    ? clockProvider.now().plus(policy.ttl()) : null;
            snapshotService.complete(snapshotId, AgentStepStatus.SUCCEEDED, resultJson,
                    resultType, resultTypeSignature, resultFingerprint, resultSizeBytes,
                    estimatedResultTokens, cacheEligible, false, null, expiresAt, durationMs,
                    null, null);
            if (!policy.eligible()) {
                invalidationService.invalidateAfterWrite(toolName, userId, snapshotService);
            }
            return result;
        } catch (Throwable failure) {
            long durationMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            snapshotService.complete(snapshotId, AgentStepStatus.FAILED, null, "", "", null,
                    null, null, false, false, null, null, durationMs,
                    failure.getClass().getSimpleName(),
                    redactor.redact(String.valueOf(failure.getMessage())));
            throw failure;
        }
    }

    /** 只读缓存命中：反序列化失败或任何异常都返回 empty 并降级为真实调用。 */
    private Optional<Object> tryCacheHit(
            ProceedingJoinPoint joinPoint,
            String toolName,
            String fingerprint,
            Long userId,
            ToolCachePolicy policy,
            String redactedArguments,
            Method method,
            MethodSignature signature
    ) {
        try {
            snapshotService.waitForRunning(toolName, fingerprint, userId);
            Optional<AgentStepSnapshot> cached = snapshotService.findCacheCandidate(
                    toolName, fingerprint, userId, policy.ttl().getSeconds());
            if (cached.isEmpty()) {
                return Optional.empty();
            }
            AgentStepSnapshot source = cached.get();
            Object restored = objectMapper.readValue(source.resultJson(),
                    objectMapper.constructType(method.getGenericReturnType()));
            if (restored == null) {
                return Optional.empty();
            }
            long cacheSnapshotId = snapshotService.begin(AgentExecutionContextHolder.get(),
                    toolName, TOOL_VERSION, signature.toLongString(), fingerprint, redactedArguments,
                    estimateTokens(redactedArguments), 0);
            snapshotService.complete(cacheSnapshotId, AgentStepStatus.CACHE_HIT,
                    source.resultJson(), source.resultType(), source.resultTypeSignature(),
                    source.resultFingerprint(), source.resultSizeBytes(),
                    source.estimatedResultTokens(), false, true, source.snapshotId(),
                    null, 0L, null, null);
            return Optional.of(restored);
        } catch (Exception cacheFailure) {
            log.warn("agent step cache hit failed tool={} exceptionType={}",
                    toolName, cacheFailure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private boolean cacheable(Method method) {
        Class<?> returnType = method.getReturnType();
        return returnType != void.class && !Void.class.equals(returnType)
                && !Publisher.class.isAssignableFrom(returnType);
    }

    private Integer estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return text.length() / 2;
    }
}
