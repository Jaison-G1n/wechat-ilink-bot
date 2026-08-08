package com.example.ilinkbot.skill.runtime;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.ConversationRuntimeContext;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.skill.SkillConfirmationRecord;
import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.routing.RouteDecision;
import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.ConfirmationRequest;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.audit.AuditRuntime;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationRuntime;
import com.example.ilinkbot.skill.runtime.idempotency.IdempotencyRuntime;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Skill 执行编排：会话推进、确认创建/消费、幂等领取与业务写入在同一事务边界内。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SkillExecutionService {

    private static final String OK_PREFIX = "OK:";

    private final SkillRegistry registry;
    private final SkillSessionStore sessionStore;
    private final ConfirmationRuntime confirmationRuntime;
    private final IdempotencyRuntime idempotencyRuntime;
    private final AuditRuntime auditRuntime;
    private final ClockProvider clockProvider;
    private final SkillRuntimeProperties properties;
    private final ObjectMapper objectMapper;

    public SkillSession newSession(RequestContext context, RouteDecision decision) {
        Instant now = clockProvider.now();
        SkillRegistry.SkillEntry entry = registry.require(decision.skillCode());
        return new SkillSession(
                UUID.randomUUID().toString(),
                context.resolvedDatabaseUserId(),
                context.conversationId(),
                decision.skillCode(),
                entry.skill().version(),
                decision.actionCode(),
                SkillSessionState.ACTIVE,
                decision.extractedParameters(),
                List.of(),
                inputSchemas(entry, decision.actionCode()),
                null,
                decision.skillCode(),
                Map.of(),
                List.of(),
                null,
                null,
                1,
                now.plus(properties.getSessionTtl()),
                now,
                now,
                0
        );
    }

    /** 执行 Skill.handle：处理 NEEDS_INPUT / NEEDS_CONFIRMATION / 直接成功。 */
    @Transactional
    public SkillResult<?> execute(
            RequestContext context,
            ConversationRuntimeContext runtime,
            SkillSession session,
            RouteDecision decision
    ) {
        SkillRegistry.SkillEntry entry = registry.require(decision.skillCode());
        Map<String, Object> merged = merge(session.collectedParameters(), decision.extractedParameters());
        Instant now = clockProvider.now();
        try {
            Object parameters = entry.codec().fromParameters(merged);
            String fingerprint = fingerprint(merged);
            SkillResult<?> cached = cachedResult(session, decision.actionCode(), fingerprint,
                    entry.skill().version(), context.traceId());
            if (cached != null) {
                audit(context, runtime, decision, session, cached, now, false, "STEP_OUTPUT_CACHE");
                return cached;
            }
            @SuppressWarnings({"rawtypes", "unchecked"})
            SkillResult<?> result = raw(entry).handle(context, session, parameters);
            if (result.status() == SkillStatus.NEEDS_INPUT) {
                SkillSession updated = session.withParameters(merged, result.missingFields(),
                        result.userMessage(), now);
                sessionStore.update(updated);
                audit(context, runtime, decision, session, result, now, false, null);
                return result;
            }
            if (result.status() == SkillStatus.NEEDS_CONFIRMATION && result.preview() != null) {
                String previewHash = previewHash(result.preview().after());
                SkillConfirmationRecord confirmation = confirmationRuntime.create(
                        session.sessionId(),
                        context.resolvedDatabaseUserId(),
                        decision.skillCode(),
                        decision.actionCode(),
                        previewHash,
                        session.dataVersion(),
                        runtime.topicVersion(),
                        properties.getConfirmationTtl());
                SkillSession updated = session.withConfirmation(
                        confirmation.confirmationId(),
                        result.preview().after(),
                        now);
                sessionStore.update(updated);
                SkillResult<?> withConfirmation = new SkillResult<>(
                        result.skillCode(), result.skillVersion(), result.actionCode(), result.status(),
                        result.structuredData(), result.missingFields(), result.preview(),
                        new ConfirmationRequest(confirmation.confirmationId(), result.actionCode(),
                                result.userMessage(), confirmation.expiresAt()),
                        result.nextActions(), result.userMessage(), result.errorCode(), result.errorMessage(),
                        result.traceId());
                audit(context, runtime, decision, session, withConfirmation, now, true, null);
                return withConfirmation;
            }
            SkillSession updated;
            if (result.status() == SkillStatus.SUCCEEDED) {
                Map<String, Object> stepOutput = new LinkedHashMap<>();
                stepOutput.put("actionCode", decision.actionCode());
                stepOutput.put("fingerprint", fingerprint);
                stepOutput.put("summary", result.userMessage());
                stepOutput.put("data", result.structuredData());
                stepOutput.put("at", now.toString());
                updated = session.withStepOutput(stepOutput, now).withExecuted(null, now);
            } else {
                updated = session.withParameters(merged, result.missingFields(), result.userMessage(), now);
            }
            sessionStore.update(updated);
            audit(context, runtime, decision, session, result, now, false, null);
            return result;
        } catch (IllegalArgumentException exception) {
            log.warn("Skill execution failed invalidParameters traceId={} skill={} action={}",
                    context.traceId(), decision.skillCode(), decision.actionCode());
            log.debug("Skill execution invalid parameter detail", exception);
            SkillResult<?> failure = SkillResult.failure(decision.skillCode(), entry.skill().version(),
                    decision.actionCode(),
                    "操作没有完成，请稍后重试。",
                    "INVALID_PARAMETERS", exception.getMessage(), context.traceId());
            audit(context, runtime, decision, session, failure, now, false, null);
            return failure;
        } catch (RuntimeException exception) {
            log.warn("Skill execution failed traceId={} skill={} action={} exceptionType={}",
                    context.traceId(), decision.skillCode(), decision.actionCode(),
                    exception.getClass().getSimpleName(), exception);
            log.debug("Skill execution failure detail", exception);
            SkillResult<?> failure = SkillResult.failure(decision.skillCode(), entry.skill().version(),
                    decision.actionCode(),
                    "操作没有完成，请稍后重试。",
                    "SKILL_EXECUTION_FAILED", exception.getMessage(), context.traceId());
            audit(context, runtime, decision, session, failure, now, false, null);
            return failure;
        }
    }

    /** 语义确认后执行写操作：绑定校验 → 原子消费 → 幂等领取 → executeConfirmed。 */
    @Transactional
    public SkillResult<?> confirmAndExecute(
            RequestContext context,
            ConversationRuntimeContext runtime,
            SkillSession session
    ) {
        Instant now = clockProvider.now();
        Optional<SkillConfirmationRecord> pending = confirmationRuntime.pendingForSession(session.sessionId());
        if (pending.isEmpty()) {
            SkillResult<?> rejected = rejected("NO_PENDING_CONFIRMATION", "当前没有待确认的操作，或该操作已被处理", context.traceId());
            audit(context, runtime, null, session, rejected, now, false, "NO_PENDING_CONFIRMATION");
            return rejected;
        }
        SkillConfirmationRecord record = pending.get();
        if (record.userId() != context.resolvedDatabaseUserId()) {
            return rejected("CONFIRMATION_USER_MISMATCH", "确认信息与当前用户不匹配", context.traceId());
        }
        if (!record.sessionId().equals(session.sessionId())) {
            return rejected("CONFIRMATION_SESSION_MISMATCH", "确认信息与当前任务不匹配", context.traceId());
        }
        if (record.topicVersion() != runtime.topicVersion()) {
            confirmationRuntime.invalidateBySession(session.sessionId());
            return rejected("TOPIC_SWITCHED", "话题已切换，旧的确认已失效，请重新查看预览并明确确认", context.traceId());
        }
        if (record.dataVersion() != session.dataVersion()) {
            confirmationRuntime.invalidateBySession(session.sessionId());
            return rejected("DATA_VERSION_CHANGED", "相关数据已变化，请重新查看预览并确认", context.traceId());
        }
        String previewHash = previewHash(session.previewData());
        if (!record.previewHash().equals(previewHash)) {
            confirmationRuntime.invalidateBySession(session.sessionId());
            return rejected("PREVIEW_CHANGED", "预览已变化，请重新查看预览并确认", context.traceId());
        }
        if (!confirmationRuntime.consume(record.confirmationId())) {
            return rejected("CONFIRMATION_CONSUMED", "该确认已过期或已被处理", context.traceId());
        }

        SkillRegistry.SkillEntry entry = registry.require(record.skillCode());
        Map<String, Object> keyParameters = idempotencyKeyParameters(session);
        String idempotencyKey = idempotencyRuntime.key(
                context.resolvedDatabaseUserId(), record.skillCode(), record.actionCode(),
                keyParameters);
        Optional<String> existing = idempotencyRuntime.existingResult(idempotencyKey);
        if (existing.isPresent()) {
            SkillResult<?> replay = SkillResult.success(record.skillCode(), entry.skill().version(),
                    record.actionCode(), existing.get(), "该操作此前已完成，结果与之前一致", context.traceId());
            audit(context, runtime, null, session, replay, now, false, "IDEMPOTENT_REPLAY");
            return replay;
        }
        if (!idempotencyRuntime.claim(context.resolvedDatabaseUserId(), record.skillCode(),
                record.actionCode(), idempotencyKey, session.collectedParameters())) {
            Optional<String> raced = idempotencyRuntime.existingResult(idempotencyKey);
            if (raced.isPresent()) {
                SkillResult<?> replay = SkillResult.success(record.skillCode(), entry.skill().version(),
                        record.actionCode(), raced.get(), "该操作正在并发处理中，已返回既有结果", context.traceId());
                audit(context, runtime, null, session, replay, now, false, "IDEMPOTENT_REPLAY");
                return replay;
            }
            return rejected("CONCURRENT_EXECUTION", "该操作正在处理中，请稍后重试", context.traceId());
        }

        try {
            if (!(entry.skill() instanceof ConfirmableBusinessSkill<?, ?> confirmable)) {
                idempotencyRuntime.delete(idempotencyKey);
                return rejected("NOT_CONFIRMABLE", "该操作不支持确认执行", context.traceId());
            }
            Object parameters = entry.codec().fromParameters(session.collectedParameters());
            @SuppressWarnings("unchecked")
            SkillResult<?> result = ((ConfirmableBusinessSkill<Object, Object>) confirmable)
                    .executeConfirmed(context, session, parameters);
            if (result.status() == SkillStatus.SUCCEEDED) {
                idempotencyRuntime.complete(idempotencyKey, OK_PREFIX + toJson(result.structuredData()));
                SkillSession completed = session.withExecuted(idempotencyKey, now);
                sessionStore.update(completed);
                audit(context, runtime, null, session, result, now, false, "CONFIRMED_EXECUTED");
                return result;
            }
            idempotencyRuntime.delete(idempotencyKey);
            audit(context, runtime, null, session, result, now, false, "CONFIRMED_FAILED");
            return result;
        } catch (IllegalArgumentException exception) {
            idempotencyRuntime.delete(idempotencyKey);
            SkillResult<?> failure = SkillResult.failure(record.skillCode(), entry.skill().version(),
                    record.actionCode(),
                    "操作没有完成，请稍后重试。",
                    "INVALID_PARAMETERS", exception.getMessage(), context.traceId());
            return failure;
        } catch (RuntimeException exception) {
            idempotencyRuntime.delete(idempotencyKey);
            SkillResult<?> failure = SkillResult.failure(record.skillCode(), entry.skill().version(),
                    record.actionCode(),
                    "操作没有完成，请稍后重试。",
                    "CONFIRMED_EXECUTION_FAILED", exception.getMessage(), context.traceId());
            audit(context, runtime, null, session, failure, now, false, "CONFIRMED_FAILED");
            return failure;
        }
    }

    @Transactional
    public SkillResult<?> cancelSession(RequestContext context, SkillSession session) {
        confirmationRuntime.invalidateBySession(session.sessionId());
        SkillSession cancelled = session.withState(SkillSessionState.CANCELLED, clockProvider.now());
        sessionStore.update(cancelled);
        return SkillResult.cancelled(session.skillCode(), session.skillVersion(), session.actionCode(),
                "已取消当前任务", context.traceId());
    }

    @Transactional
    public SkillSession pause(RequestContext context, SkillSession session) {
        SkillSession paused = session.withState(SkillSessionState.PAUSED, clockProvider.now());
        return sessionStore.update(paused);
    }

    @Transactional
    public SkillSession resume(RequestContext context, SkillSession session) {
        if (session.isExpired(clockProvider.now())) {
            throw new IllegalStateException("skill session expired");
        }
        SkillSession active = session.withState(SkillSessionState.ACTIVE, clockProvider.now());
        return sessionStore.update(active);
    }

    private List<ExpectedInputSchema> inputSchemas(SkillRegistry.SkillEntry entry, String actionCode) {
        if (entry.skill() instanceof SkillInputSchemaProvider provider) {
            return provider.expectedInputs(actionCode);
        }
        return List.of();
    }

    private Map<String, Object> merge(Map<String, Object> sessionParams, Map<String, Object> decisionParams) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (sessionParams != null) {
            merged.putAll(sessionParams);
        }
        if (decisionParams != null) {
            merged.putAll(decisionParams);
        }
        return merged;
    }

    /** GENERATE/READ 类动作的结果缓存：同 action + 参数指纹命中时直接复用，不重复调用模型。 */
    private SkillResult<?> cachedResult(SkillSession session, String actionCode, String fingerprint,
            int skillVersion, String traceId) {
        for (Map<String, Object> output : session.stepOutputs()) {
            if (actionCode.equals(output.get("actionCode")) && fingerprint.equals(output.get("fingerprint"))
                    && output.get("data") != null) {
                return SkillResult.success(session.skillCode(), skillVersion, actionCode, output.get("data"),
                        "已复用上次生成结果（未重新调用模型）。如需重新生成，请明确要求。", traceId);
            }
        }
        return null;
    }

    private String fingerprint(Map<String, Object> parameters) {
        try {
            String canonical = objectMapper.writeValueAsString(new TreeMap<>(parameters == null ? Map.of() : parameters));
            return sha256Hex(canonical);
        } catch (Exception exception) {
            return String.valueOf(parameters);
        }
    }

    private SkillResult<?> rejected(String errorCode, String errorMessage, String traceId) {
        return new SkillResult<>(null, 0, null, SkillStatus.REJECTED, null, List.of(), null, null,
                List.of(), errorMessage, errorCode, errorMessage, traceId);
    }

    @SuppressWarnings("rawtypes")
    private BusinessSkill raw(SkillRegistry.SkillEntry entry) {
        return entry.skill();
    }

    private String previewHash(Map<String, Object> previewData) {
        // 先按 key 排序再哈希：预览 map 的键顺序不应影响校验，
        // 否则会话经数据库往返（键序变化）后确认会误判为 PREVIEW_CHANGED。
        Map<String, Object> canonical = previewData == null || previewData.isEmpty()
                ? Map.of() : new TreeMap<>(previewData);
        return ConfirmationRuntime.sha256(toJson(canonical));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("skill result JSON serialization failed", exception);
        }
    }

    private void audit(
            RequestContext context,
            ConversationRuntimeContext runtime,
            RouteDecision decision,
            SkillSession session,
            SkillResult<?> result,
            Instant startedAt,
            boolean confirmationRequired,
            String confirmationResult
    ) {
        try {
            String actionCode = result.actionCode() != null ? result.actionCode() : session.actionCode();
            SkillRegistry.SkillEntry entry = registry.find(result.skillCode() == null ? session.skillCode() : result.skillCode())
                    .orElse(null);
            String risk = entry == null ? "" : String.valueOf(entry.riskLevel(actionCode));
            SkillExecutionAuditRecord record = new SkillExecutionAuditRecord(
                    0, context.traceId(), context.requestId(), context.resolvedDatabaseUserId(),
                    context.conversationId(), context.originalText(),
                    decision == null ? "SKILL_CONFIRM" : decision.routeType().name(),
                    decision == null ? "" : decision.toString(),
                    result.status().name(),
                    decision == null ? "[]" : toJson(decision.routeReasonCodes()),
                    result.skillCode() == null ? session.skillCode() : result.skillCode(),
                    result.skillVersion(),
                    actionCode,
                    risk,
                    AuditRuntime.mask(toJson(session.collectedParameters())),
                    toJson(result.missingFields() == null ? List.<MissingField>of() : result.missingFields()),
                    session.currentState().name(),
                    result.preview() == null ? "" : result.preview().summary(),
                    confirmationRequired,
                    confirmationResult,
                    "[]",
                    session.idempotencyKey(),
                    result.status().name(),
                    result.errorCode(),
                    result.errorMessage(),
                    startedAt,
                    clockProvider.now(),
                    com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord.RoutingMetrics.empty()
            );
            auditRuntime.record(record);
        } catch (RuntimeException exception) {
            // 审计失败不破坏核心业务
        }
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    /** 幂等键的业务身份：除用户输入外，叠加预览中的业务编号，避免同参数的新任务被旧任务重放。 */
    private Map<String, Object> idempotencyKeyParameters(SkillSession session) {
        Map<String, Object> parameters = new LinkedHashMap<>(session.collectedParameters());
        if (session.previewData() != null) {
            addBusinessIdentity(parameters, session.previewData(), "weeklyPlanId");
            addBusinessIdentity(parameters, session.previewData(), "taskId");
        }
        return parameters;
    }

    private void addBusinessIdentity(Map<String, Object> parameters, Map<String, Object> previewData, String key) {
        if (previewData.get(key) != null) {
            parameters.put(key, previewData.get(key));
        }
    }
}
