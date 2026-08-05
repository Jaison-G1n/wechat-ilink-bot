package com.example.ilinkbot.routing;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.ContextAssembler;
import com.example.ilinkbot.context.ConversationRuntimeContext;
import com.example.ilinkbot.context.ConversationSummaryService;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.context.RequestContextFactory;
import com.example.ilinkbot.context.RuntimeContextStore;
import com.example.ilinkbot.router.FastTextRoute;
import com.example.ilinkbot.router.FastTextRouteClassifier;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.skill.runtime.SkillExecutionService;
import com.example.ilinkbot.skill.runtime.SkillRegistry;
import com.example.ilinkbot.skill.api.CancellableBusinessSkill;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.time.Instant;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Skill 消息管线：控制指令 → ExpectedInput → 规则路由 → 意图模型 → 普通对话兜底。
 * 高置信请求进入 Skill Runtime；只读旧能力以 READ_ONLY_INTERRUPT 委托并恢复 active Session；
 * 未命中返回 empty，由现有 Router 继续处理。
 */
@Component
@ConditionalOnProperty(prefix = "skill-runtime", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SkillMessagePipeline {

    private static final Logger log = LoggerFactory.getLogger(SkillMessagePipeline.class);
    private static final Set<String> CAPABILITY_SIGNALS = Set.of(
            "安排", "计划", "帮我", "预算", "目标", "训练", "健身", "跑步", "记录", "查看", "查询",
            "吃什么", "晚餐", "菜谱", "菜单", "冰箱", "库存", "档案", "体重", "身高", "热量", "采购",
            "总结", "汇总", "提醒", "天气", "下雨", "温度", "几号", "几点");
    private static final Set<String> VAGUE_AFFIRMATIONS = Set.of(
            "好", "好的", "可以", "可以的", "行", "行的", "没问题", "是", "要", "需要");

    private final SkillRuntimeProperties properties;
    private final RequestContextFactory requestContextFactory;
    private final ContextAssembler contextAssembler;
    private final RuntimeContextStore runtimeContextStore;
    private final SkillSessionStore sessionStore;
    private final ControlCommandMatcher controlCommandMatcher;
    private final ExpectedInputMatcher expectedInputMatcher;
    private final RuleBasedSkillRouter ruleBasedSkillRouter;
    private final IntentModelRouter intentModelRouter;
    private final LegacyReadOnlyDelegate legacyReadOnlyDelegate;
    private final SkillExecutionService skillExecutionService;
    private final ConversationSummaryService conversationSummaryService;
    private final SkillRegistry skillRegistry;
    private final ClockProvider clockProvider;
    private final FastTextRouteClassifier fastTextRouteClassifier;
    private final RoutingMetricsRecorder routingMetricsRecorder;

    public SkillMessagePipeline(
            SkillRuntimeProperties properties,
            RequestContextFactory requestContextFactory,
            ContextAssembler contextAssembler,
            RuntimeContextStore runtimeContextStore,
            SkillSessionStore sessionStore,
            ControlCommandMatcher controlCommandMatcher,
            ExpectedInputMatcher expectedInputMatcher,
            RuleBasedSkillRouter ruleBasedSkillRouter,
            IntentModelRouter intentModelRouter,
            LegacyReadOnlyDelegate legacyReadOnlyDelegate,
            SkillExecutionService skillExecutionService,
            ConversationSummaryService conversationSummaryService,
            SkillRegistry skillRegistry,
            ClockProvider clockProvider,
            FastTextRouteClassifier fastTextRouteClassifier,
            RoutingMetricsRecorder routingMetricsRecorder
    ) {
        this.properties = properties;
        this.requestContextFactory = requestContextFactory;
        this.contextAssembler = contextAssembler;
        this.runtimeContextStore = runtimeContextStore;
        this.sessionStore = sessionStore;
        this.controlCommandMatcher = controlCommandMatcher;
        this.expectedInputMatcher = expectedInputMatcher;
        this.ruleBasedSkillRouter = ruleBasedSkillRouter;
        this.intentModelRouter = intentModelRouter;
        this.legacyReadOnlyDelegate = legacyReadOnlyDelegate;
        this.skillExecutionService = skillExecutionService;
        this.conversationSummaryService = conversationSummaryService;
        this.skillRegistry = skillRegistry;
        this.clockProvider = clockProvider;
        this.fastTextRouteClassifier = fastTextRouteClassifier;
        this.routingMetricsRecorder = routingMetricsRecorder;
    }

    public Optional<TextRouteResult> route(String userId, String text, String contextToken, String inboundMessageId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        RequestContext request = requestContextFactory.create(userId, text, contextToken, inboundMessageId);
        if (request.resolvedDatabaseUserId() == null) {
            return Optional.empty();
        }
        return route(request, text);
    }

    /** 统一路由入口：HTTP 与微信共用同一管线，request 由 RequestContextFactory 构建。 */
    public Optional<TextRouteResult> route(RequestContext request, String text) {
        if (!properties.isEnabled() || request.resolvedDatabaseUserId() == null) {
            return Optional.empty();
        }
        Instant startedAt = clockProvider.now();
        RoutingObservation observation = new RoutingObservation();
        try {
            return doRoute(request, text, observation);
        } finally {
            observation.totalLatencyMs = Duration.between(startedAt, clockProvider.now()).toMillis();
            routingMetricsRecorder.record(request, observation, startedAt);
        }
    }

    private Optional<TextRouteResult> doRoute(
            RequestContext request,
            String text,
            RoutingObservation observation
    ) {
        ContextAssembler.AssembledContext assembled = contextAssembler.assemble(request);
        ConversationRuntimeContext runtime = assembled.runtime();
        Optional<SkillSession> active = assembled.activeSession();

        ControlCommand command = controlCommandMatcher.match(text);
        if (command.type() != ControlCommandType.NONE && hasSkillState(runtime, active)) {
            observation.finalRouteSource = "CONTROL";
            observation.relation = command.type().name();
            observation.responseStatus = "HANDLED";
            return Optional.of(handleControl(request, runtime, active, command));
        }

        Optional<TextRouteResult> fieldAnswer = tryFieldAnswer(request, runtime, active, text);
        if (fieldAnswer.isPresent()) {
            observation.markExpectedInput();
            return fieldAnswer;
        }

        Optional<TextRouteResult> vague = handleVagueAffirmation(request, runtime, active, text);
        if (vague.isPresent()) {
            observation.finalRouteSource = "VAGUE";
            observation.responseStatus = "HANDLED";
            return vague;
        }

        RouteDecision decision = ruleBasedSkillRouter.classify(text);
        if (decision.routeType() == RouteType.LEGACY_DELEGATE) {
            observation.markLegacy(decision.relation().name());
            observation.decision = decision.toString();
            return handleLegacy(request, runtime, active, decision);
        }
        if (decision.routeType() == RouteType.SKILL) {
            observation.markRule(decision.relation().name(), decision.skillCode(), decision.actionCode(),
                    decision.riskLevel() == null ? "" : decision.riskLevel().name());
            observation.decision = decision.toString();
            return Optional.of(handleSkill(request, runtime, active, decision, text));
        }

        // 规则未命中任何技能时才拒绝普通发布意图（小红书发布技能优先）。
        if (isPublishRequest(text)) {
            observation.finalRouteSource = "PUBLISH_REJECTED";
            observation.responseStatus = "REJECTED";
            observation.markClarification();
            return Optional.of(TextRouteResult.handled(
                    "当前阶段只完成草稿和审核，发布能力尚未启用。下一步：继续完善草稿或提交人工审核。"));
        }

        if (shouldAskModel(text)) {
            // 旧工具域（FastTextRouteClassifier 明确 TOOL_AGENT）不交给意图模型，
            // 避免“查询小红书笔记/提醒”等被模型幻觉路由进 Skill，直接回退旧路由。
            if (fastTextRouteClassifier.classify(text) == FastTextRoute.TOOL_AGENT) {
                observation.markFallback("TOOL_AGENT", "LEGACY_TOOL_DOMAIN");
                return trackUnrelatedTurn(request, runtime, active);
            }
            long modelStartedAt = System.nanoTime();
            RouteDecision modelDecision = intentModelRouter.route(text, List.copyOf(skillRegistry.codes()));
            observation.markModel(
                    (int) Duration.ofNanos(System.nanoTime() - modelStartedAt).toMillis(),
                    "intent-model");
            observation.decision = modelDecision.toString();
            observation.relation = modelDecision.relation().name();
            observation.routeCandidateCount = skillRegistry.codes().size();
            if (modelDecision.relation() == RelationType.AMBIGUOUS) {
                observation.markClarification();
            }
            if (modelDecision.routeType() == RouteType.SKILL) {
                observation.skillCode = modelDecision.skillCode() == null ? "" : modelDecision.skillCode();
                observation.actionCode = modelDecision.actionCode() == null ? "" : modelDecision.actionCode();
                observation.riskLevel = modelDecision.riskLevel() == null ? "" : modelDecision.riskLevel().name();
                return Optional.of(handleSkill(request, runtime, active, modelDecision, text));
            }
        }

        if (!StringUtils.hasText(observation.finalRouteSource)) {
            observation.markFallback(fastTextRouteClassifier.classify(text).name(), "NO_ROUTE_MATCHED");
        }
        return trackUnrelatedTurn(request, runtime, active);
    }

    /** 仅当存在技能会话/暂停会话/待确认时，控制词才由技能管线接管，否则放行给后续路由。 */
    private boolean hasSkillState(ConversationRuntimeContext runtime, Optional<SkillSession> active) {
        if (active.isPresent()) {
            return true;
        }
        if (runtime == null) {
            return false;
        }
        return runtime.pendingConfirmationId() != null
                || (runtime.pausedSkillSessionIds() != null && !runtime.pausedSkillSessionIds().isEmpty());
    }

    /** 草稿/笔记发布意图：明确拒绝而非伪装成功；周计划发布等旧链路不受影响。 */
    private boolean isPublishRequest(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        return containsAny(text, "发布草稿", "发到小红书", "发小红书", "把草稿发")
                || (containsAny(text, "发布", "发出去") && containsAny(text, "草稿", "笔记"));
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }

    /** skill 会话中的模糊肯定词由 Skill 接管，绝不落回 agent Tool 去“确认”或乱触发工具。 */
    private Optional<TextRouteResult> handleVagueAffirmation(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> active,
            String text
    ) {
        String value = text == null ? "" : text.trim();
        if ("继续".equals(value) || "接着来".equals(value)) {
            SkillSession resumed = resumeLatest(request, runtime);
            if (resumed != null) {
                return Optional.of(TextRouteResult.handled("已恢复" + resumed.skillCode() + "："
                        + (StringUtils.hasText(resumed.lastQuestion()) ? resumed.lastQuestion()
                        : "请继续补充信息。")));
            }
            if (active.isEmpty()) {
                return Optional.empty();
            }
            SkillSession session = active.get();
            return Optional.of(TextRouteResult.handled(
                    StringUtils.hasText(session.lastQuestion()) ? session.lastQuestion() : "请继续。"));
        }
        if (active.isEmpty()) {
            return Optional.empty();
        }
        if (!VAGUE_AFFIRMATIONS.contains(value)) {
            return Optional.empty();
        }
        SkillSession session = active.get();
        if (runtime.pendingConfirmationId() != null) {
            return Optional.of(TextRouteResult.handled(
                    "请明确回复“确认" + session.actionCode() + "”，模糊的“好/可以/行”不能确认高风险操作。"));
        }
        if (!session.missingFields().isEmpty()) {
            return Optional.of(TextRouteResult.handled(
                    StringUtils.hasText(session.lastQuestion()) ? session.lastQuestion() : "请继续补充信息。"));
        }
        return Optional.empty();
    }

    private Optional<TextRouteResult> tryFieldAnswer(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> active,
            String text
    ) {
        if (active.isEmpty()) {
            return Optional.empty();
        }
        SkillSession session = active.get();
        if (session.missingFields().isEmpty()) {
            return Optional.empty();
        }
        // 明显的新意图（规则命中）优先于字段补答，避免把“预算100”误当运动时长
        if (ruleBasedSkillRouter.classify(text).routeType() != RouteType.NONE) {
            return Optional.empty();
        }
        ExpectedInputMatch match = expectedInputMatcher.match(text, session.expectedInputSchema());
        if (match.mismatch() || match.matched().isEmpty()) {
            // 明显不符合字段类型 → 重新进入意图路由，不强制写入当前字段
            return Optional.empty();
        }
        Map<String, Object> merged = new LinkedHashMap<>(session.collectedParameters());
        merged.putAll(match.matched());
        merged.put("userText", text);
        SkillSession updated = session.withParameters(merged, match.stillMissing(), null, clockProvider.now());
        SkillSession stored = sessionStore.update(updated);
        RouteDecision decision = RouteDecision.skill(RelationType.FIELD_ANSWER, session.skillCode(),
                session.actionCode(), match.matched(), 100,
                skillRegistry.require(session.skillCode()).riskLevel(session.actionCode()), "FIELD_ANSWER");
        SkillResult<?> result = skillExecutionService.execute(request, runtime, stored, decision);
        return Optional.of(finish(request, runtime, stored, decision, result));
    }

    private TextRouteResult handleSkill(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> active,
            RouteDecision decision,
            String text
    ) {
        RouteDecision effective = withUserText(decision, text);
        SkillSession session;
        ConversationRuntimeContext nextRuntime = runtime;
        if (active.isPresent() && active.get().skillCode().equals(decision.skillCode())
                && active.get().currentState() == SkillSessionState.ACTIVE) {
            session = active.get();
        } else {
            if (active.isPresent()) {
                SkillSession paused = skillExecutionService.pause(request, active.get());
                List<String> pausedIds = new ArrayList<>(runtime.pausedSkillSessionIds());
                if (!pausedIds.contains(paused.sessionId())) {
                    pausedIds.add(paused.sessionId());
                }
                nextRuntime = nextRuntime.withPausedSessions(pausedIds)
                        .withActiveSkillSessionId(null)
                        .withPendingConfirmationId(null)
                        .withTopicVersion(runtime.topicVersion() + 1);
            }
            session = skillExecutionService.newSession(request, effective);
            sessionStore.create(session);
            nextRuntime = nextRuntime.withActiveSkillSessionId(session.sessionId());
        }
        SkillResult<?> result = skillExecutionService.execute(request, nextRuntime, session, effective);
        return finish(request, nextRuntime, session, effective, result);
    }

    private RouteDecision withUserText(RouteDecision decision, String text) {
        if (decision == null || decision.routeType() != RouteType.SKILL) {
            return decision;
        }
        Map<String, Object> parameters = new LinkedHashMap<>(decision.extractedParameters());
        parameters.put("userText", text);
        return new RouteDecision(decision.routeType(), decision.relation(), decision.skillCode(),
                decision.actionCode(), parameters, decision.ruleScore(), decision.riskLevel(),
                decision.routeReasonCodes(), decision.modelConfidence(), decision.ambiguities());
    }

    private Optional<TextRouteResult> handleLegacy(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> active,
            RouteDecision decision
    ) {
        ConversationRuntimeContext nextRuntime = runtime;
        if (decision.relation() == RelationType.MIXED && !decision.extractedParameters().isEmpty()) {
            // MIXED：先保存晚餐参数，再执行只读查询，结束后提示继续晚餐流程
            SkillSession session;
            if (active.isPresent() && active.get().skillCode().equals("DINNER_BUDGET_PLANNING")) {
                session = active.get();
            } else {
                if (active.isPresent()) {
                    SkillSession paused = skillExecutionService.pause(request, active.get());
                    List<String> pausedIds = new ArrayList<>(runtime.pausedSkillSessionIds());
                    if (!pausedIds.contains(paused.sessionId())) {
                        pausedIds.add(paused.sessionId());
                    }
                    nextRuntime = nextRuntime.withPausedSessions(pausedIds)
                            .withActiveSkillSessionId(null)
                            .withTopicVersion(runtime.topicVersion() + 1);
                }
                RouteDecision dinnerDecision = RouteDecision.skill(RelationType.NEW_TOPIC,
                        "DINNER_BUDGET_PLANNING", "PLAN_DINNER", decision.extractedParameters(), 90,
                        com.example.ilinkbot.skill.api.RiskLevel.GENERATE, "MIXED_DINNER_PARAMS");
                session = skillExecutionService.newSession(request, dinnerDecision);
                sessionStore.create(session);
                nextRuntime = nextRuntime.withActiveSkillSessionId(session.sessionId());
            }
            SkillSession updated = session.withParameters(merge(session.collectedParameters(),
                    decision.extractedParameters()), List.of(), null, clockProvider.now());
            sessionStore.update(updated);
        }
        Optional<String> reply = legacyReadOnlyDelegate.execute(request, decision);
        if (reply.isEmpty()) {
            return Optional.empty();
        }
        nextRuntime = nextRuntime.withLastReadOnlyIntent(decision.actionCode());
        runtimeContextStore.save(nextRuntime);
        String suffix = "";
        if (active.isPresent()) {
            suffix = "\n\n（你刚才的" + active.get().skillCode() + "任务还在进行，"
                    + (StringUtils.hasText(active.get().lastQuestion()) ? active.get().lastQuestion() : "随时可以继续")
                    + "）";
        }
        return Optional.of(TextRouteResult.handled(reply.get() + suffix));
    }

    private String replyText(SkillResult<?> result) {
        if (result == null) {
            return "操作没有完成，请稍后重试。";
        }
        if (StringUtils.hasText(result.userMessage())) {
            return result.userMessage();
        }
        if (result.status() == SkillStatus.FAILED) {
            log.warn("技能失败且无用户文案 traceId={} skill={} action={} code={} detail={}",
                    result.traceId(), result.skillCode(), result.actionCode(),
                    result.errorCode(), result.errorMessage());
            return "操作没有完成，请稍后重试。";
        }
        return "处理完成。";
    }

    private TextRouteResult handleControl(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> active,
            ControlCommand command
    ) {
        switch (command.type()) {
            case CONFIRM -> {
                if (active.isEmpty()) {
                    return TextRouteResult.handled("当前没有进行中的任务可以确认。");
                }
                if (runtime.pendingConfirmationId() == null) {
                    return TextRouteResult.handled("当前没有待确认的高风险操作，请先查看预览。");
                }
                if (command.actionKeyword() != null && !actionKeywordMatches(active.get(), command.actionKeyword())) {
                    return TextRouteResult.handled("请确认与当前预览一致的操作（当前："
                            + active.get().actionCode() + "），模糊的“好/可以/行”不能确认高风险操作。");
                }
                SkillResult<?> result = skillExecutionService.confirmAndExecute(request, runtime, active.get());
                runtimeContextStore.save(runtime.withPendingConfirmationId(null));
                return TextRouteResult.handled(replyText(result));
            }
            case CANCEL -> {
                if (active.isEmpty()) {
                    return TextRouteResult.handled("当前没有进行中的任务。");
                }
                SkillSession session = active.get();
                String reply = "已取消当前任务。";
                SkillRegistry.SkillEntry entry = skillRegistry.find(session.skillCode()).orElse(null);
                if (entry != null && entry.skill() instanceof CancellableBusinessSkill<?, ?> cancellable) {
                    Object parameters = entry.codec().fromParameters(session.collectedParameters());
                    SkillResult<?> cancelled = ((CancellableBusinessSkill<Object, Object>) cancellable)
                            .cancel(request, session, parameters);
                    if (cancelled != null && StringUtils.hasText(cancelled.userMessage())) {
                        reply = cancelled.userMessage();
                    }
                }
                skillExecutionService.cancelSession(request, session);
                runtimeContextStore.save(runtime.withActiveSkillSessionId(null).withPendingConfirmationId(null));
                return TextRouteResult.handled(reply);
            }
            case PAUSE -> {
                if (active.isEmpty()) {
                    return TextRouteResult.handled("当前没有进行中的任务。");
                }
                SkillSession paused = skillExecutionService.pause(request, active.get());
                List<String> pausedIds = new ArrayList<>(runtime.pausedSkillSessionIds());
                if (!pausedIds.contains(paused.sessionId())) {
                    pausedIds.add(paused.sessionId());
                }
                runtimeContextStore.save(runtime.withPausedSessions(pausedIds)
                        .withActiveSkillSessionId(null).withPendingConfirmationId(null));
                return TextRouteResult.handled("已暂停当前任务，随时说“继续”恢复。");
            }
            case RESUME -> {
                SkillSession resumed = resumeLatest(request, runtime);
                if (resumed == null) {
                    return TextRouteResult.handled("当前没有可恢复的任务。");
                }
                return TextRouteResult.handled("已恢复" + resumed.skillCode() + "："
                        + (StringUtils.hasText(resumed.lastQuestion()) ? resumed.lastQuestion()
                        : "请继续补充信息。"));
            }
            case RESTART -> {
                if (active.isPresent()) {
                    skillExecutionService.cancelSession(request, active.get());
                }
                runtimeContextStore.save(runtime.withActiveSkillSessionId(null)
                        .withPendingConfirmationId(null).withPausedSessions(List.of()));
                return TextRouteResult.handled("已重新开始，请重新描述你的需求。");
            }
            case STATUS -> {
                if (active.isEmpty()) {
                    return TextRouteResult.handled("当前没有进行中的任务。");
                }
                SkillSession session = active.get();
                return TextRouteResult.handled("当前任务：" + session.skillCode() + " / " + session.actionCode()
                        + (StringUtils.hasText(session.lastQuestion()) ? "。下一步：" + session.lastQuestion() : "。"));
            }
            default -> {
                return TextRouteResult.handled("收到。");
            }
        }
    }

    private SkillSession resumeLatest(RequestContext request, ConversationRuntimeContext runtime) {
        List<String> pausedIds = runtime.pausedSkillSessionIds();
        for (int i = pausedIds.size() - 1; i >= 0; i--) {
            Optional<SkillSession> candidate = sessionStore.findById(pausedIds.get(i), request.resolvedDatabaseUserId());
            if (candidate.isPresent() && candidate.get().currentState() == SkillSessionState.PAUSED
                    && !candidate.get().isExpired(clockProvider.now())) {
                SkillSession resumed = skillExecutionService.resume(request, candidate.get());
                List<String> remaining = new ArrayList<>(pausedIds);
                remaining.remove(i);
                runtimeContextStore.save(runtime.withPausedSessions(remaining)
                        .withActiveSkillSessionId(resumed.sessionId()));
                return resumed;
            }
        }
        return null;
    }

    private TextRouteResult finish(
            RequestContext request,
            ConversationRuntimeContext runtime,
            SkillSession session,
            RouteDecision decision,
            SkillResult<?> result
    ) {
        ConversationRuntimeContext next = runtime.withUnrelatedTurnCount(0);
        if (result.status() == SkillStatus.NEEDS_CONFIRMATION && result.confirmation() != null) {
            next = next.withPendingConfirmationId(result.confirmation().confirmationId());
        } else if (result.status() == SkillStatus.SUCCEEDED) {
            next = next.withPendingConfirmationId(null).withLastCompletedSkill(session.skillCode());
        }
        runtimeContextStore.save(next);
        conversationSummaryService.update(next, session.skillCode(), result.userMessage(),
                List.of(), List.of(), result.missingFields().stream().map(field -> field.field()).toList());
        return TextRouteResult.handled(replyText(result));
    }

    private Optional<TextRouteResult> trackUnrelatedTurn(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> active
    ) {
        if (active.isEmpty()) {
            return Optional.empty();
        }
        int count = runtime.unrelatedTurnCount() + 1;
        ConversationRuntimeContext next = runtime.withUnrelatedTurnCount(count);
        if (count >= properties.getMaxUnrelatedTurns()) {
            skillExecutionService.pause(request, active.get());
            next = next.withActiveSkillSessionId(null).withUnrelatedTurnCount(0);
        }
        runtimeContextStore.save(next);
        return Optional.empty();
    }

    private boolean shouldAskModel(String text) {
        if (!StringUtils.hasText(text) || text.length() > 80) {
            return false;
        }
        return CAPABILITY_SIGNALS.stream().anyMatch(text::contains);
    }

    private boolean actionKeywordMatches(SkillSession session, String keyword) {
        String action = session.actionCode() == null ? "" : session.actionCode();
        if (action.contains("RECORD_COMPLETION") || action.contains("RECORD")) {
            return keyword.contains("记录") || keyword.contains("运动") || keyword.contains("跑步")
                    || keyword.contains("训练") || keyword.contains("跑") || keyword.contains("练");
        }
        if (action.contains("UPDATE_PROFILE") || action.contains("SET_GOAL")) {
            return keyword.contains("修改") || keyword.contains("更新") || keyword.contains("设置")
                    || keyword.contains("目标") || keyword.contains("档案") || keyword.contains("体重")
                    || keyword.contains("身高");
        }
        if (action.contains("DELETE")) {
            return keyword.contains("删除") || keyword.contains("清除");
        }
        return true;
    }

    private Map<String, Object> merge(Map<String, Object> left, Map<String, Object> right) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (left != null) {
            merged.putAll(left);
        }
        if (right != null) {
            merged.putAll(right);
        }
        return merged;
    }
}
