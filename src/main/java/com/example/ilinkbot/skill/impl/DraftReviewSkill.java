package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.repository.content.DraftRevisionRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository.DraftRow;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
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

/** 草稿审核：单字段修改保留其他字段、乐观锁、审批需确认、批准不等于发布。 */
@Component
public class DraftReviewSkill implements
        ConfirmableBusinessSkill<Map<String, Object>, Object>,
        SkillParameterCodec<Map<String, Object>>,
        SkillInputSchemaProvider {

    public static final String CODE = "DRAFT_REVIEW";
    private static final int VERSION = 1;

    private final PublishDraftPhase2Repository draftRepository;
    private final DraftRevisionRepository revisionRepository;
    private final PublishDraftService publishDraftService;

    public DraftReviewSkill(PublishDraftPhase2Repository draftRepository,
            DraftRevisionRepository revisionRepository, PublishDraftService publishDraftService) {
        this.draftRepository = draftRepository;
        this.revisionRepository = revisionRepository;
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
        return new SkillMetadata(CODE, "草稿审核", "查看/修改/审批/驳回草稿",
                Map.of(
                        "VIEW_DRAFT", RiskLevel.READ,
                        "UPDATE_TITLE", RiskLevel.WRITE,
                        "UPDATE_BODY", RiskLevel.WRITE,
                        "UPDATE_TOPICS", RiskLevel.WRITE,
                        "UPDATE_COVER_TEXT", RiskLevel.WRITE,
                        "MARK_NEEDS_REVISION", RiskLevel.WRITE,
                        "APPROVE_DRAFT", RiskLevel.WRITE,
                        "REJECT_DRAFT", RiskLevel.WRITE));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        return switch (session.actionCode()) {
            case "VIEW_DRAFT" -> viewDraft(context, session, parameters);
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

    @Override
    public Map<String, Object> fromParameters(Map<String, Object> parameters) {
        return parameters == null ? Map.of() : parameters;
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("REJECT_DRAFT".equals(actionCode)) {
            return List.of(new ExpectedInputSchema("reason", FieldType.FREE_TEXT, true, null, null,
                    List.of(), "驳回原因是什么？"));
        }
        return List.of();
    }

    private SkillResult<Object> viewDraft(RequestContext context, SkillSession session,
            Map<String, Object> parameters) {
        long draftId = requireDraftId(parameters);
        DraftResult result = publishDraftService.getDraft(context.userId(), draftId);
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                result.success() ? "草稿：" + result.title() + "（状态见 structuredData）。"
                        : "草稿查询失败：" + result.errorMessage(),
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

    private long requireDraftId(Map<String, Object> parameters) {
        Object value = parameters == null ? null : parameters.get("draftId");
        if (value == null) {
            throw new IllegalArgumentException("draftId is required");
        }
        return Long.parseLong(value.toString());
    }

    private String string(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return StringUtils.hasText(text) ? text : null;
    }
}
