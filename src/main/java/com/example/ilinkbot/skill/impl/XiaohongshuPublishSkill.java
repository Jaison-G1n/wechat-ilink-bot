package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.blogger.SingleNoteWorkflowResult;
import com.example.ilinkbot.model.content.dto.DraftEditRequest;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.blogger.SingleNotePublishingService;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 小红书发布技能：根据主题生成单篇图文草稿，预览后经用户明确确认再发布。
 * 底层复用 SingleNotePublishingService 的 prepare/confirm 链路（含图片生成与 MCP 发布）。
 */
@Component
public class XiaohongshuPublishSkill implements
        ConfirmableBusinessSkill<XiaohongshuPublishSkill.PublishParameters, Object>,
        SkillParameterCodec<XiaohongshuPublishSkill.PublishParameters>,
        SkillInputSchemaProvider {

    public static final String CODE = "XIAOHONGSHU_PUBLISH";
    public static final String ACTION_PREPARE = "PREPARE_NOTE";
    public static final String ACTION_PUBLISH = "PUBLISH_NOTE";
    public static final String ACTION_VIEW = "VIEW_NOTE";
    public static final String ACTION_UPDATE_TITLE = "UPDATE_TITLE";
    public static final String ACTION_UPDATE_BODY = "UPDATE_BODY";
    public static final String ACTION_UPDATE_TOPICS = "UPDATE_TOPICS";
    public static final String ACTION_REGENERATE_TITLE = "REGENERATE_TITLE";
    public static final String ACTION_REGENERATE_BODY = "REGENERATE_BODY";
    public static final String ACTION_REGENERATE_TOPICS = "REGENERATE_TOPICS";

    private static final int VERSION = 1;
    private static final Pattern TOPIC_AFTER_COLON = Pattern.compile("[:：]\\s*(.+)$");
    private static final Pattern TOPIC_AFTER_KEYWORD =
            Pattern.compile("(?:主题|笔记|内容)(?:是|为|：|:)\\s*(.+)");
    private static final Pattern EDIT_VALUE = Pattern.compile(
            "(?:标题|题目|正文|内容|话题|标签)\\s*(?:改成|改为|换成|改到|设定为|是|为)\\s*[:：]?\\s*(.+)$");

    private final SingleNotePublishingService singleNotePublishingService;
    private final PublishDraftService publishDraftService;

    public XiaohongshuPublishSkill(SingleNotePublishingService singleNotePublishingService,
            PublishDraftService publishDraftService) {
        this.singleNotePublishingService = singleNotePublishingService;
        this.publishDraftService = publishDraftService;
    }

    public record PublishParameters(String topic, Long draftId, String editValue, List<String> topicTags) {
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
        return new SkillMetadata(CODE, "小红书发布", "生成单篇小红书图文笔记草稿，预览/修改/重新生成后确认发布到小红书",
                Map.ofEntries(
                        Map.entry(ACTION_PREPARE, RiskLevel.GENERATE),
                        Map.entry(ACTION_PUBLISH, RiskLevel.WRITE),
                        Map.entry(ACTION_VIEW, RiskLevel.READ),
                        Map.entry(ACTION_UPDATE_TITLE, RiskLevel.WRITE),
                        Map.entry(ACTION_UPDATE_BODY, RiskLevel.WRITE),
                        Map.entry(ACTION_UPDATE_TOPICS, RiskLevel.WRITE),
                        Map.entry(ACTION_REGENERATE_TITLE, RiskLevel.GENERATE),
                        Map.entry(ACTION_REGENERATE_BODY, RiskLevel.GENERATE),
                        Map.entry(ACTION_REGENERATE_TOPICS, RiskLevel.GENERATE)));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session, PublishParameters parameters) {
        return switch (session.actionCode()) {
            case ACTION_PREPARE -> prepareNote(context, session, parameters);
            case ACTION_VIEW -> viewNote(context, session);
            case ACTION_UPDATE_TITLE, ACTION_UPDATE_BODY, ACTION_UPDATE_TOPICS ->
                    updateField(context, session, parameters);
            case ACTION_REGENERATE_TITLE, ACTION_REGENERATE_BODY, ACTION_REGENERATE_TOPICS ->
                    regenerateField(context, session, parameters);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作：" + session.actionCode(), context.traceId());
        };
    }

    @Override
    public SkillResult<Object> executeConfirmed(
            RequestContext context, SkillSession session, PublishParameters parameters) {
        return publishNote(context, session, parameters);
    }

    private SkillResult<Object> prepareNote(
            RequestContext context, SkillSession session, PublishParameters parameters) {
        if (!StringUtils.hasText(parameters.topic())) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("topic", "主题不能为空")),
                    "请告诉我这篇小红书笔记的主题（例如：今天的减脂早餐）。", context.traceId());
        }
        try {
            SingleNoteWorkflowResult prepared =
                    singleNotePublishingService.prepare(context.userId(), parameters.topic().trim());
            if (prepared == null || !prepared.success()) {
                return SkillResult.failure(CODE, VERSION, session.actionCode(),
                        prepared == null ? "PREPARE_FAILED" : prepared.errorCode(),
                        prepared == null ? "草稿生成失败" : prepared.errorMessage(), context.traceId());
            }
            Map<String, Object> after = Map.of(
                    "draftId", prepared.draftId(),
                    "title", nullToEmpty(prepared.title()),
                    "body", nullToEmpty(prepared.body()),
                    "mediaCount", prepared.mediaCount());
            String message = "草稿已生成：《" + nullToEmpty(prepared.title()) + "》"
                    + (prepared.mediaCount() > 0 ? "，配图 " + prepared.mediaCount() + " 张" : "")
                    + "。确认发布到小红书吗？回复“确认发布”。";
            return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(),
                    new ActionPreview(ACTION_PUBLISH, "发布一篇小红书图文笔记", Map.of(), after),
                    null, message, context.traceId());
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PREPARE_FAILED",
                    "草稿生成失败：" + exception.getMessage(), context.traceId());
        }
    }

    private SkillResult<Object> publishNote(
            RequestContext context, SkillSession session, PublishParameters parameters) {
        Long draftId = parameters.draftId();
        if (draftId == null && session.previewData() != null) {
            Object value = session.previewData().get("draftId");
            if (value instanceof Number number) {
                draftId = number.longValue();
            }
        }
        if (draftId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_ID_MISSING",
                    "缺少草稿 ID，请重新生成草稿后再确认发布", context.traceId());
        }
        try {
            SingleNoteWorkflowResult published =
                    singleNotePublishingService.confirm(context.userId(), draftId, true);
            if (published == null || !published.success()) {
                return SkillResult.failure(CODE, VERSION, session.actionCode(),
                        published == null ? "PUBLISH_FAILED" : published.errorCode(),
                        published == null ? "发布失败" : published.errorMessage(), context.traceId());
            }
            return SkillResult.success(CODE, VERSION, session.actionCode(), published,
                    "已发布到小红书：《" + nullToEmpty(published.title()) + "》", context.traceId());
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "PUBLISH_FAILED",
                    "发布失败：" + exception.getMessage(), context.traceId());
        }
    }

    @Override
    public PublishParameters fromParameters(Map<String, Object> parameters) {
        Map<String, Object> source = parameters == null ? Map.of() : parameters;
        String text = source.get("userText") == null ? "" : source.get("userText").toString();
        String editValue = stringValue(source.get("value"), editValueFromText(text));
        return new PublishParameters(
                stringValue(source.get("topic"), topicFromText(text)),
                longValue(source.get("draftId")),
                editValue,
                topicTagsFromValue(editValue));
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if (!ACTION_PREPARE.equals(actionCode)) {
            if (ACTION_UPDATE_TITLE.equals(actionCode) || ACTION_UPDATE_BODY.equals(actionCode)
                    || ACTION_UPDATE_TOPICS.equals(actionCode)) {
                return List.of(new ExpectedInputSchema("value", FieldType.FREE_TEXT, true,
                        null, null, List.of(), "要改成什么内容？"));
            }
            return List.of();
        }
        return List.of(new ExpectedInputSchema("topic", FieldType.FREE_TEXT, true,
                null, null, List.of(), "请告诉我这篇小红书笔记的主题"));
    }

    private SkillResult<Object> viewNote(RequestContext context, SkillSession session) {
        Long draftId = resolveDraftId(context, session, new PublishParameters(null, null, null, List.of()));
        if (draftId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_ID_MISSING",
                    "还没有草稿，请先告诉我主题生成一篇笔记。", context.traceId());
        }
        try {
            return confirmationPreview(context, session,
                    publishDraftService.getDraft(context.userId(), draftId), "当前草稿：");
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_LOAD_FAILED",
                    "草稿加载失败：" + exception.getMessage(), context.traceId());
        }
    }

    private SkillResult<Object> updateField(RequestContext context, SkillSession session,
            PublishParameters parameters) {
        Long draftId = resolveDraftId(context, session, parameters);
        if (draftId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_ID_MISSING",
                    "缺少草稿 ID，请先告诉我主题生成一篇笔记。", context.traceId());
        }
        String value = parameters.editValue();
        if (!StringUtils.hasText(value)) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("value", "缺少修改值")),
                    switch (session.actionCode()) {
                        case ACTION_UPDATE_TITLE -> "要把标题改成什么？";
                        case ACTION_UPDATE_BODY -> "要把正文改成什么？";
                        default -> "要把话题改成什么（多个话题用顿号或逗号分隔）？";
                    }, context.traceId());
        }
        try {
            List<String> topics = ACTION_UPDATE_TOPICS.equals(session.actionCode())
                    ? parameters.topicTags() : List.of();
            if (ACTION_UPDATE_TOPICS.equals(session.actionCode()) && topics.isEmpty()) {
                topics = topicTagsFromValue(value);
            }
            DraftEditRequest request = switch (session.actionCode()) {
                case ACTION_UPDATE_TITLE -> new DraftEditRequest(value, null, null, null, null, null);
                case ACTION_UPDATE_BODY -> new DraftEditRequest(null, value, null, null, null, null);
                default -> new DraftEditRequest(null, null, topics, null, null, null);
            };
            DraftResult updated = publishDraftService.editDraft(context.userId(), draftId, request);
            if (updated == null || !updated.success()) {
                return SkillResult.failure(CODE, VERSION, session.actionCode(),
                        updated == null ? "EDIT_FAILED" : updated.errorCode(),
                        updated == null ? "草稿修改失败" : updated.errorMessage(), context.traceId());
            }
            return confirmationPreview(context, session,
                    publishDraftService.getDraft(context.userId(), draftId),
                    "已更新" + fieldLabel(session.actionCode()) + "。");
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "EDIT_FAILED",
                    "草稿修改失败：" + exception.getMessage(), context.traceId());
        }
    }

    private SkillResult<Object> regenerateField(RequestContext context, SkillSession session,
            PublishParameters parameters) {
        Long draftId = resolveDraftId(context, session, parameters);
        if (draftId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DRAFT_ID_MISSING",
                    "缺少草稿 ID，请先告诉我主题生成一篇笔记。", context.traceId());
        }
        try {
            String field = switch (session.actionCode()) {
                case ACTION_REGENERATE_TITLE -> "title";
                case ACTION_REGENERATE_BODY -> "body";
                default -> "topicTags";
            };
            DraftResult regenerated = publishDraftService.regenerateField(context.userId(), draftId,
                    new DraftRegenerateRequest(List.of(field), null));
            if (regenerated == null || !regenerated.success()) {
                return SkillResult.failure(CODE, VERSION, session.actionCode(),
                        regenerated == null ? "REGENERATE_FAILED" : regenerated.errorCode(),
                        regenerated == null ? "重新生成失败" : regenerated.errorMessage(), context.traceId());
            }
            return confirmationPreview(context, session,
                    publishDraftService.getDraft(context.userId(), draftId),
                    "已重新生成" + fieldLabel(session.actionCode()) + "。");
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "REGENERATE_FAILED",
                    "重新生成失败：" + exception.getMessage(), context.traceId());
        }
    }

    /** 编辑/重生成/查看后统一回到"确认发布"预览，保证确认的永远是最新草稿。 */
    private SkillResult<Object> confirmationPreview(RequestContext context, SkillSession session,
            DraftResult draft, String prefix) {
        if (draft == null || !draft.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    draft == null ? "DRAFT_LOAD_FAILED" : draft.errorCode(),
                    draft == null ? "草稿加载失败" : draft.errorMessage(), context.traceId());
        }
        int mediaCount = draft.mediaItems() == null ? 0 : draft.mediaItems().size();
        Map<String, Object> after = Map.of(
                "draftId", draft.draftId(),
                "title", nullToEmpty(draft.title()),
                "body", nullToEmpty(draft.body()),
                "mediaCount", mediaCount);
        String statusNote = "VALIDATION_FAILED".equals(draft.status())
                || "FILL_FAILED".equals(draft.status())
                || "PUBLISH_FAILED".equals(draft.status())
                ? "（草稿未通过校验，请再修改或重新生成后再确认）" : "";
        String message = (StringUtils.hasText(prefix) ? prefix : "")
                + "《" + nullToEmpty(draft.title()) + "》"
                + (mediaCount > 0 ? "，配图 " + mediaCount + " 张" : "")
                + statusNote + "。确认发布到小红书吗？回复“确认发布”。";
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(),
                new ActionPreview(ACTION_PUBLISH, "发布一篇小红书图文笔记", Map.of(), after),
                null, message, context.traceId());
    }

    private Long resolveDraftId(RequestContext context, SkillSession session, PublishParameters parameters) {
        if (parameters.draftId() != null) {
            return parameters.draftId();
        }
        if (session.previewData() != null) {
            Object value = session.previewData().get("draftId");
            if (value instanceof Number number) {
                return number.longValue();
            }
        }
        try {
            SingleNoteWorkflowResult latest = singleNotePublishingService.status(context.userId(), null);
            if (latest != null && latest.success() && latest.draftId() != null) {
                return latest.draftId();
            }
        } catch (RuntimeException ignored) {
            // 没有草稿时统一返回 DRAFT_ID_MISSING
        }
        return null;
    }

    private String fieldLabel(String actionCode) {
        return switch (actionCode) {
            case ACTION_UPDATE_TITLE, ACTION_REGENERATE_TITLE -> "标题";
            case ACTION_UPDATE_BODY, ACTION_REGENERATE_BODY -> "正文";
            default -> "话题";
        };
    }

    private String editValueFromText(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        Matcher matcher = EDIT_VALUE.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).replaceAll("[。！!？?；;，,\\s]+$", "").trim();
        }
        return null;
    }

    private List<String> topicTagsFromValue(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        return java.util.Arrays.stream(value.split("[，,、;；\\s]+"))
                .filter(StringUtils::hasText)
                .map(String::trim)
                .toList();
    }

    private String topicFromText(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        String value = text.trim();
        Matcher colon = TOPIC_AFTER_COLON.matcher(value);
        if (colon.find()) {
            return colon.group(1).trim();
        }
        Matcher keyword = TOPIC_AFTER_KEYWORD.matcher(value);
        if (keyword.find()) {
            return keyword.group(1).trim();
        }
        return null;
    }

    private String stringValue(Object value, String fallback) {
        if (value instanceof String text && StringUtils.hasText(text)) {
            return text;
        }
        return fallback;
    }

    private Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && text.matches("\\d+")) {
            return Long.parseLong(text);
        }
        return null;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
