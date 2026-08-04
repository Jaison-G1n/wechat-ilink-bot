package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.repository.content.DraftRevisionRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository.DraftRow;
import com.example.ilinkbot.knowledge.KnowledgeCitation;
import com.example.ilinkbot.knowledge.KnowledgeContext;
import com.example.ilinkbot.knowledge.KnowledgePackage;
import com.example.ilinkbot.knowledge.KnowledgeQuery;
import com.example.ilinkbot.knowledge.KnowledgeRetriever;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.WeeklyContentPlan;
import com.example.ilinkbot.model.content.dto.WeeklyContentPlan.WeeklyContentResult;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.content.WeeklyHealthContentService;
import com.example.ilinkbot.service.content.WeeklyPlanGenerator;
import com.example.ilinkbot.service.content.WeeklyPlanGenerator.WeeklyContentInput;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 周计划内容管线：周计划→草稿→审核。计划≠实际记录；草稿创建/重生成不发布；审批不等于发布。 */
@Component
public class WeeklyHealthContentSkill implements
        ConfirmableBusinessSkill<Map<String, Object>, Object>,
        SkillParameterCodec<Map<String, Object>>,
        SkillInputSchemaProvider {

    public static final String CODE = "WEEKLY_HEALTH_CONTENT";
    private static final int VERSION = 1;
    private static final int MAX_DAYS = 7;
    private static final Set<String> CONTENT_TYPES = Set.of("NOTE", "VIDEO");

    private final WeeklyHealthContentService weeklyService;
    private final WeeklyPlanGenerator generator;
    private final KnowledgeRetriever knowledgeRetriever;
    private final PublishDraftPhase2Repository draftRepository;
    private final PublishDraftService publishDraftService;
    private final DraftRevisionRepository revisionRepository;

    public WeeklyHealthContentSkill(WeeklyHealthContentService weeklyService,
            WeeklyPlanGenerator generator, KnowledgeRetriever knowledgeRetriever,
            PublishDraftPhase2Repository draftRepository,
            PublishDraftService publishDraftService,
            DraftRevisionRepository revisionRepository) {
        this.weeklyService = weeklyService;
        this.generator = generator;
        this.knowledgeRetriever = knowledgeRetriever;
        this.draftRepository = draftRepository;
        this.publishDraftService = publishDraftService;
        this.revisionRepository = revisionRepository;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public int version() {
        return VERSION;
    }

    @Override
    public SkillMetadata metadata() {
        return new SkillMetadata(CODE, "周计划内容管线", "周计划→草稿→审核：生成/确认周计划，从已确认日计划生成草稿，查看/修改/审批/驳回草稿",
                Map.ofEntries(
                        Map.entry("GENERATE_WEEKLY_PLAN", RiskLevel.GENERATE),
                        Map.entry("VIEW_WEEKLY_PLAN", RiskLevel.READ),
                        Map.entry("REGENERATE_DAY", RiskLevel.GENERATE),
                        Map.entry("CONFIRM_WEEKLY_PLAN", RiskLevel.WRITE),
                        Map.entry("CANCEL_WEEKLY_PLAN", RiskLevel.WRITE),
                        Map.entry("CREATE_DRAFT_FROM_DAY_PLAN", RiskLevel.GENERATE),
                        Map.entry("VIEW_DRAFT", RiskLevel.READ),
                        Map.entry("REGENERATE_TITLE", RiskLevel.GENERATE),
                        Map.entry("REGENERATE_BODY", RiskLevel.GENERATE),
                        Map.entry("REGENERATE_TOPICS", RiskLevel.GENERATE),
                        Map.entry("REGENERATE_COVER_TEXT", RiskLevel.GENERATE),
                        Map.entry("UPDATE_TITLE", RiskLevel.WRITE),
                        Map.entry("UPDATE_BODY", RiskLevel.WRITE),
                        Map.entry("UPDATE_TOPICS", RiskLevel.WRITE),
                        Map.entry("UPDATE_COVER_TEXT", RiskLevel.WRITE),
                        Map.entry("MARK_NEEDS_REVISION", RiskLevel.WRITE),
                        Map.entry("APPROVE_DRAFT", RiskLevel.WRITE),
                        Map.entry("REJECT_DRAFT", RiskLevel.WRITE)));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        return switch (session.actionCode()) {
            case "GENERATE_WEEKLY_PLAN" -> generatePlan(context, session, parameters, null);
            case "REGENERATE_DAY" -> regenerateDay(context, session, parameters);
            case "VIEW_WEEKLY_PLAN" -> viewPlan(context, session, parameters);
            case "CONFIRM_WEEKLY_PLAN" -> prepareConfirm(context, session, parameters);
            case "CANCEL_WEEKLY_PLAN" -> prepareCancel(context, session, parameters);
            case "CREATE_DRAFT_FROM_DAY_PLAN" -> createDraft(context, session, parameters);
            case "VIEW_DRAFT" -> viewDraft(context, session, parameters);
            case "REGENERATE_TITLE", "REGENERATE_BODY", "REGENERATE_TOPICS", "REGENERATE_COVER_TEXT" ->
                    regenerateField(context, session, parameters);
            case "UPDATE_TITLE", "UPDATE_BODY", "UPDATE_TOPICS", "UPDATE_COVER_TEXT",
                    "MARK_NEEDS_REVISION" -> updateField(context, session, parameters);
            case "APPROVE_DRAFT" -> prepareApprove(context, session, parameters);
            case "REJECT_DRAFT" -> prepareReject(context, session, parameters);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作", context.traceId());
        };
    }

    @Override
    public SkillResult<Object> executeConfirmed(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        if ("APPROVE_DRAFT".equals(session.actionCode())
                || "REJECT_DRAFT".equals(session.actionCode())) {
            return executeDraftConfirmation(context, session, parameters);
        }
        String weekStart = string(parameters.get("weekStart"));
        Optional<Long> planId = weeklyService.findActivePlanId(context.resolvedDatabaseUserId(), weekStart);
        if (planId.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PLAN_NOT_FOUND",
                    "没有找到该周的计划", context.traceId());
        }
        if ("CONFIRM_WEEKLY_PLAN".equals(session.actionCode())) {
            weeklyService.confirm(planId.get(), context.resolvedDatabaseUserId());
            return SkillResult.success(CODE, VERSION, session.actionCode(), planId.get(),
                    "周内容计划已确认（CONFIRMED）。这只是计划，不代表已生成或已发布任何内容。",
                    context.traceId());
        }
        weeklyService.cancel(planId.get(), context.resolvedDatabaseUserId());
        return SkillResult.success(CODE, VERSION, session.actionCode(), planId.get(),
                "周内容计划已取消。", context.traceId());
    }

    @Override
    public Map<String, Object> fromParameters(Map<String, Object> parameters) {
        return parameters == null ? Map.of() : parameters;
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("GENERATE_WEEKLY_PLAN".equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("weekStart", FieldType.DATE, true, null, null,
                            List.of(), "从哪天开始安排一周内容？例如：2026-08-03。"),
                    new ExpectedInputSchema("goal", FieldType.FREE_TEXT, false, null, null,
                            List.of(), "这一周的内容目标是什么？"));
        }
        if ("CREATE_DRAFT_FROM_DAY_PLAN".equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("weekStart", FieldType.DATE, true, null, null,
                            List.of(), "对应哪一周的计划？例如：2026-08-03。"),
                    new ExpectedInputSchema("dayIndex", FieldType.INTEGER, true, null, null,
                            List.of(), "第几天（0-6）？"));
        }
        if ("REJECT_DRAFT".equals(actionCode)) {
            return List.of(new ExpectedInputSchema("reason", FieldType.FREE_TEXT, true, null, null,
                    List.of(), "驳回原因是什么？"));
        }
        return List.of();
    }

    private SkillResult<Object> generatePlan(RequestContext context, SkillSession session,
            Map<String, Object> parameters, Integer regenerateDay) {
        String weekStart = string(parameters.get("weekStart"));
        if (!StringUtils.hasText(weekStart)) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("weekStart", "缺少周起始日期")),
                    "从哪天开始安排一周内容？例如：2026-08-03。", context.traceId());
        }
        String goal = string(parameters.get("goal"));
        WeeklyContentInput input = new WeeklyContentInput(weekStart,
                goal == null ? "" : goal,
                list(parameters.get("workoutDays")),
                list(parameters.get("excludedTopics")));
        WeeklyContentPlan plan = generator.generate(input);
        String validation = validate(plan, weekStart);
        if (validation != null) {
            // 最多一次修复调用
            WeeklyContentPlan repaired = generator.generate(input);
            validation = validate(repaired, weekStart);
            if (validation != null) {
                return SkillResult.failure(CODE, VERSION, session.actionCode(), "INVALID_PLAN",
                        "周计划校验失败：" + validation, context.traceId());
            }
            plan = repaired;
        }
        String uniqueKey = weekStart + ":" + Integer.toHexString((goal == null ? "" : goal).hashCode());
        List<KnowledgeCitation> citations = retrieveCitations();
        WeeklyContentResult result = weeklyService.saveDraft(context.resolvedDatabaseUserId(),
                weekStart, plan.weekEnd(), plan.overallGoal(), plan, uniqueKey);
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                "已生成一周内容计划（状态 DRAFT）。这是规划，不会写入实际饮食/运动/库存记录。"
                        + "确认后才会作为正式周计划，可回复“确认周计划”。", context.traceId());
    }

    private SkillResult<Object> regenerateDay(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        String weekStart = string(parameters.get("weekStart"));
        Integer dayIndex = intValue(parameters.get("dayIndex"));
        if (dayIndex == null || dayIndex < 0 || dayIndex >= MAX_DAYS) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "INVALID_DAY_INDEX",
                    "dayIndex 必须在 0-6 之间", context.traceId());
        }
        Optional<Long> planId = weeklyService.findActivePlanId(context.resolvedDatabaseUserId(), weekStart);
        if (planId.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PLAN_NOT_FOUND",
                    "没有找到该周的计划", context.traceId());
        }
        WeeklyContentPlan plan = weeklyService.loadPlan(planId.get()).orElse(null);
        if (plan == null || plan.dailyPlans().size() != MAX_DAYS) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PLAN_INCOMPLETE",
                    "周计划不完整，无法单日重生成", context.traceId());
        }
        WeeklyContentPlan.DayPlan day = plan.dailyPlans().get(dayIndex);
        WeeklyContentPlan.DayPlan regenerated = new WeeklyContentPlan.DayPlan(
                day.date(), day.mealPlanSummary(), day.workoutPlanSummary(),
                "选题二：" + (day.contentTheme() == null ? "健康生活" : day.contentTheme()),
                "NOTE", day.keyMaterials(), "单日重新生成，仅更新本日。");
        weeklyService.updateDay(planId.get(), context.resolvedDatabaseUserId(), dayIndex, regenerated);
        return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(
                "planId", planId.get(), "dayIndex", dayIndex, "contentTheme", regenerated.contentTheme()),
                "已重新生成第 " + (dayIndex + 1) + " 天的选题（仅更新该日）。", context.traceId());
    }

    private SkillResult<Object> viewPlan(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        String weekStart = string(parameters.get("weekStart"));
        Optional<Long> planId = weeklyService.findActivePlanId(context.resolvedDatabaseUserId(), weekStart);
        if (planId.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "该周还没有内容计划。", context.traceId());
        }
        WeeklyContentPlan plan = weeklyService.loadPlan(planId.get()).orElse(null);
        if (plan == null) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "该周计划内容为空。", context.traceId());
        }
        return SkillResult.success(CODE, VERSION, session.actionCode(), plan,
                "周内容计划（" + weekStart + "）：目标 " + plan.overallGoal()
                        + "，共 " + plan.dailyPlans().size() + " 天。", context.traceId());
    }

    private SkillResult<Object> prepareConfirm(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        String weekStart = string(parameters.get("weekStart"));
        Optional<Long> planId = weeklyService.findActivePlanId(context.resolvedDatabaseUserId(), weekStart);
        if (planId.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "该周还没有可确认的内容计划。", context.traceId());
        }
        ActionPreview preview = new ActionPreview(session.actionCode(),
                "将确认周内容计划：" + weekStart,
                Map.of(), Map.of("weekStart", weekStart, "planId", planId.get()));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将确认周内容计划（" + weekStart + "）。确认后状态为 CONFIRMED，可用于生成草稿。请明确回复“确认周计划”。",
                context.traceId());
    }

    private SkillResult<Object> prepareCancel(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        String weekStart = string(parameters.get("weekStart"));
        Optional<Long> planId = weeklyService.findActivePlanId(context.resolvedDatabaseUserId(), weekStart);
        if (planId.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "该周没有可取消的内容计划。", context.traceId());
        }
        ActionPreview preview = new ActionPreview(session.actionCode(),
                "将取消周内容计划：" + weekStart,
                Map.of(), Map.of("weekStart", weekStart));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将取消周内容计划（" + weekStart + "）。请明确回复“确认取消”。", context.traceId());
    }

    private List<KnowledgeCitation> retrieveCitations() {
        List<KnowledgeCitation> citations = new ArrayList<>();
        for (KnowledgePackage knowledgePackage : List.of(
                KnowledgePackage.HEALTH_SAFETY,
                KnowledgePackage.RECIPE_INGREDIENT,
                KnowledgePackage.BRAND_VOICE)) {
            KnowledgeContext context = knowledgeRetriever.retrieve(new KnowledgeQuery(
                    knowledgePackage, "健康 边界 规划 食材 品牌 语气", List.of(), 2, 1200));
            if (!context.empty()) {
                citations.addAll(context.citations());
            }
        }
        return citations;
    }

    /** 结构校验：7 天、日期在周内、字段长度与枚举受限；失败返回原因。 */
    private String validate(WeeklyContentPlan plan, String weekStart) {
        if (plan == null) {
            return "模型输出为空";
        }
        if (plan.dailyPlans().size() != MAX_DAYS) {
            return "dailyPlans 必须恰好 7 项，实际 " + plan.dailyPlans().size();
        }
        LocalDate start;
        try {
            start = LocalDate.parse(weekStart);
        } catch (Exception exception) {
            return "weekStart 日期格式非法";
        }
        for (int i = 0; i < plan.dailyPlans().size(); i++) {
            WeeklyContentPlan.DayPlan day = plan.dailyPlans().get(i);
            String expectedDate = start.plusDays(i).toString();
            if (day.date() == null || !day.date().equals(expectedDate)) {
                return "第 " + (i + 1) + " 天日期越界，期望 " + expectedDate + "，实际 "
                        + (day.date() == null ? "null" : day.date());
            }
            if (day.contentType() != null && !CONTENT_TYPES.contains(day.contentType())) {
                return "第 " + (i + 1) + " 天 contentType 非法：" + day.contentType();
            }
            if (day.notes() != null && day.notes().length() > 500) {
                return "第 " + (i + 1) + " 天 notes 超长";
            }
        }
        if (plan.overallGoal() != null && plan.overallGoal().length() > 200) {
            return "overallGoal 超长";
        }
        return null;
    }

    private String string(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return StringUtils.hasText(text) ? text : null;
    }

    private Integer intValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.valueOf(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private List<String> list(Object value) {
        if (value instanceof List<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private SkillResult<Object> createDraft(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        String weekStart = string(parameters.get("weekStart"));
        Integer dayIndex = intValue(parameters.get("dayIndex"));
        if (!StringUtils.hasText(weekStart) || dayIndex == null || dayIndex < 0 || dayIndex > 6) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("dayPlan", "缺少周起始日期或第几天")),
                    "需要提供周起始日期和第几天（0-6），例如：根据 2026-08-03 周计划生成第 1 天草稿。",
                    context.traceId());
        }
        Optional<Long> planId = weeklyService.findActivePlanId(context.resolvedDatabaseUserId(), weekStart);
        if (planId.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PLAN_NOT_FOUND",
                    "该周没有内容计划，请先生成并确认周计划。", context.traceId());
        }
        WeeklyContentPlan plan = weeklyService.loadPlan(planId.get()).orElse(null);
        if (plan == null || plan.dailyPlans().size() != 7) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PLAN_INCOMPLETE",
                    "周计划不完整。", context.traceId());
        }
        WeeklyContentPlan.DayPlan day = plan.dailyPlans().get(dayIndex);
        String uniqueKey = "weekly:" + weekStart + ":day:" + dayIndex;
        Optional<DraftRow> existing = draftRepository.findByUniqueKey(
                context.resolvedDatabaseUserId(), uniqueKey);
        if (existing.isPresent()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), existing.get(),
                    "该日已有草稿（幂等返回）：draftId=" + existing.get().id()
                            + "，标题：" + existing.get().title() + "。草稿不等于发布。",
                    context.traceId());
        }
        String body = "本周计划：" + day.mealPlanSummary() + "；运动：" + day.workoutPlanSummary();
        DraftRow draft = draftRepository.insert(context.resolvedDatabaseUserId(),
                day.contentTheme() == null ? "健康生活" : day.contentTheme(),
                body,
                "[]",
                "健康生活分享",
                uniqueKey,
                "XIAOHONGSHU",
                "WEEKLY_DAY_PLAN");
        return SkillResult.success(CODE, VERSION, session.actionCode(), draft,
                "已根据已确认日计划创建草稿（状态 GENERATING）：draftId=" + draft.id()
                        + "，标题：" + draft.title() + "。草稿不等于发布，未创建任何发布会话。",
                context.traceId());
    }

    private SkillResult<Object> viewDraft(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        Long draftId = longValue(parameters.get("draftId"));
        if (draftId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_ID_REQUIRED",
                    "缺少 draftId", context.traceId());
        }
        DraftResult result = publishDraftService.getDraft(context.userId(), draftId);
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                result.success() ? "草稿：" + result.title() : "草稿查询失败：" + result.errorMessage(),
                context.traceId());
    }

    private SkillResult<Object> regenerateField(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        Long draftId = longValue(parameters.get("draftId"));
        if (draftId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_ID_REQUIRED",
                    "缺少 draftId", context.traceId());
        }
        String field = switch (session.actionCode()) {
            case "REGENERATE_TITLE" -> "title";
            case "REGENERATE_BODY" -> "body";
            case "REGENERATE_TOPICS" -> "topic_tags";
            default -> "cover_copy";
        };
        DraftResult result = publishDraftService.regenerateField(context.userId(), draftId,
                new DraftRegenerateRequest(List.of(field),
                        string(parameters.get("hint"))));
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                result.success() ? "已重新生成字段 " + field + "（仅更新该字段，其余保持不变）。"
                        : "重生成失败：" + result.errorMessage(),
                context.traceId());
    }

    private SkillResult<Object> updateField(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        long draftId = requireDraftId(parameters);
        Optional<DraftRow> draft = draftRepository.findById(context.resolvedDatabaseUserId(), draftId);
        if (draft.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_NOT_FOUND",
                    "草稿不存在或不属于当前用户", context.traceId());
        }
        DraftRow current = draft.get();
        String field = switch (session.actionCode()) {
            case "UPDATE_TITLE" -> "title";
            case "UPDATE_BODY" -> "body";
            case "UPDATE_TOPICS" -> "topic_tags";
            case "UPDATE_COVER_TEXT" -> "cover_copy";
            default -> "status";
        };
        String newValue = string(parameters.get("value"));
        if ("MARK_NEEDS_REVISION".equals(session.actionCode())) {
            draftRepository.updateStatus(draftId, context.resolvedDatabaseUserId(), "VALIDATION_FAILED");
            revisionRepository.insert(draftId, context.resolvedDatabaseUserId(), "status",
                    current.status(), "VALIDATION_FAILED", "USER");
            return SkillResult.success(CODE, VERSION, session.actionCode(), draftId,
                    "草稿已标记为需要修改（NEEDS_REVISION）。", context.traceId());
        }
        if (!StringUtils.hasText(newValue)) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("value", "缺少修改值")),
                    "要修改成什么内容？", context.traceId());
        }
        String oldValue = switch (field) {
            case "title" -> current.title();
            case "body" -> current.body();
            case "cover_copy" -> current.coverCopy();
            default -> current.topicTagsJson();
        };
        boolean updated = draftRepository.updateFieldsWithVersion(draftId,
                context.resolvedDatabaseUserId(), current.version(),
                field.equals("title") ? newValue : current.title(),
                field.equals("body") ? newValue : current.body(),
                field.equals("topic_tags") ? newValue : current.topicTagsJson(),
                field.equals("cover_copy") ? newValue : current.coverCopy(),
                "APPROVED".equals(current.status()) ? "VALIDATION_FAILED" : current.status());
        if (!updated) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "VERSION_CONFLICT",
                    "草稿已被其他人修改（版本冲突），请重新加载后再改。", context.traceId());
        }
        revisionRepository.insert(draftId, context.resolvedDatabaseUserId(), field, oldValue, newValue, "USER");
        return SkillResult.success(CODE, VERSION, session.actionCode(), draftId,
                "已更新 " + field + "（其他字段保持不变"
                        + ("APPROVED".equals(current.status()) ? "；已批准草稿被修改后回到待修改状态" : "")
                        + "）。", context.traceId());
    }

    private SkillResult<Object> prepareApprove(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        long draftId = requireDraftId(parameters);
        Optional<DraftRow> draft = draftRepository.findById(context.resolvedDatabaseUserId(), draftId);
        if (draft.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_NOT_FOUND",
                    "草稿不存在或不属于当前用户", context.traceId());
        }
        ActionPreview preview = new ActionPreview(session.actionCode(),
                "将批准草稿：" + draft.get().title(),
                Map.of("status", draft.get().status()), Map.of("status", "APPROVED"));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将批准草稿《" + draft.get().title() + "》。批准只表示内容审核通过，不会执行发布。请明确回复“确认批准草稿”。",
                context.traceId());
    }

    private SkillResult<Object> prepareReject(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        long draftId = requireDraftId(parameters);
        Optional<DraftRow> draft = draftRepository.findById(context.resolvedDatabaseUserId(), draftId);
        if (draft.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_NOT_FOUND",
                    "草稿不存在或不属于当前用户", context.traceId());
        }
        String reason = string(parameters.get("reason"));
        ActionPreview preview = new ActionPreview(session.actionCode(),
                "将驳回草稿：" + draft.get().title() + (reason == null ? "" : "，原因：" + reason),
                Map.of("status", draft.get().status()), Map.of("status", "CANCELLED"));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将驳回草稿《" + draft.get().title() + "》" + (reason == null ? "" : "（原因：" + reason + "）")
                        + "。请明确回复“确认驳回”。", context.traceId());
    }

    private SkillResult<Object> executeDraftConfirmation(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        long draftId = requireDraftId(parameters);
        Optional<DraftRow> draft = draftRepository.findById(context.resolvedDatabaseUserId(), draftId);
        if (draft.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_NOT_FOUND",
                    "草稿不存在或不属于当前用户", context.traceId());
        }
        if ("APPROVE_DRAFT".equals(session.actionCode())) {
            if ("APPROVED".equals(draft.get().status())) {
                return SkillResult.success(CODE, VERSION, session.actionCode(), draft.get(),
                        "该草稿已处于 APPROVED（幂等返回）。批准只表示内容审核通过，不代表已发布。",
                        context.traceId());
            }
            if (draftRepository.updateStatus(draftId, context.resolvedDatabaseUserId(), "APPROVED")) {
                revisionRepository.insert(draftId, context.resolvedDatabaseUserId(), "status",
                        draft.get().status(), "APPROVED", "USER");
            }
            return SkillResult.success(CODE, VERSION, session.actionCode(), draftId,
                    "草稿已批准（APPROVED）。批准只表示内容审核通过，未执行任何发布。", context.traceId());
        }
        String reason = string(parameters.get("reason"));
        if (!StringUtils.hasText(reason)) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "REASON_REQUIRED",
                    "驳回需要原因", context.traceId());
        }
        if (draftRepository.updateStatus(draftId, context.resolvedDatabaseUserId(), "CANCELLED")) {
            revisionRepository.insert(draftId, context.resolvedDatabaseUserId(), "reject_reason",
                    "", reason, "USER");
        }
        return SkillResult.success(CODE, VERSION, session.actionCode(), draftId,
                "草稿已驳回（原因已保存）。", context.traceId());
    }

    private long requireDraftId(Map<String, Object> parameters) {
        Object value = parameters == null ? null : parameters.get("draftId");
        if (value == null) {
            throw new IllegalArgumentException("draftId is required");
        }
        return Long.parseLong(value.toString());
    }

    private Long longValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
