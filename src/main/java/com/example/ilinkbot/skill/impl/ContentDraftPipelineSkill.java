package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository.DraftRow;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.WeeklyContentPlan;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.content.WeeklyHealthContentService;
import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 草稿生成管线：只允许从已确认日计划创建草稿；创建草稿不发布、不建发布会话。 */
@Component
public class ContentDraftPipelineSkill implements
        BusinessSkill<Map<String, Object>, Object>,
        SkillParameterCodec<Map<String, Object>>,
        SkillInputSchemaProvider {

    public static final String CODE = "CONTENT_DRAFT_PIPELINE";
    private static final int VERSION = 1;

    private final WeeklyHealthContentService weeklyService;
    private final PublishDraftPhase2Repository draftRepository;
    private final PublishDraftService publishDraftService;

    public ContentDraftPipelineSkill(WeeklyHealthContentService weeklyService,
            PublishDraftPhase2Repository draftRepository, PublishDraftService publishDraftService) {
        this.weeklyService = weeklyService;
        this.draftRepository = draftRepository;
        this.publishDraftService = publishDraftService;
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
        return new SkillMetadata(CODE, "内容草稿管线", "从已确认日计划生成/查看/重生成小红书草稿",
                Map.of(
                        "CREATE_DRAFT_FROM_DAY_PLAN", RiskLevel.GENERATE,
                        "VIEW_DRAFT", RiskLevel.READ,
                        "REGENERATE_TITLE", RiskLevel.GENERATE,
                        "REGENERATE_BODY", RiskLevel.GENERATE,
                        "REGENERATE_TOPICS", RiskLevel.GENERATE,
                        "REGENERATE_COVER_TEXT", RiskLevel.GENERATE));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        return switch (session.actionCode()) {
            case "CREATE_DRAFT_FROM_DAY_PLAN" -> createDraft(context, session, parameters);
            case "VIEW_DRAFT" -> viewDraft(context, session, parameters);
            case "REGENERATE_TITLE", "REGENERATE_BODY", "REGENERATE_TOPICS", "REGENERATE_COVER_TEXT" ->
                    regenerateField(context, session, parameters);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作", context.traceId());
        };
    }

    @Override
    public Map<String, Object> fromParameters(Map<String, Object> parameters) {
        return parameters == null ? Map.of() : parameters;
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("CREATE_DRAFT_FROM_DAY_PLAN".equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("weekStart", FieldType.DATE, true, null, null,
                            List.of(), "对应哪一周的计划？例如：2026-08-03。"),
                    new ExpectedInputSchema("dayIndex", FieldType.INTEGER, true, null, null,
                            List.of(), "第几天（0-6）？"));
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
