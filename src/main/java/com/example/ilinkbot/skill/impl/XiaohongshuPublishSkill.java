package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.blogger.SingleNoteWorkflowResult;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.blogger.SingleNotePublishingService;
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

    private static final int VERSION = 1;
    private static final Pattern TOPIC_AFTER_COLON = Pattern.compile("[:：]\\s*(.+)$");
    private static final Pattern TOPIC_AFTER_KEYWORD =
            Pattern.compile("(?:主题|笔记|内容)(?:是|为|：|:)\\s*(.+)");

    private final SingleNotePublishingService singleNotePublishingService;

    public XiaohongshuPublishSkill(SingleNotePublishingService singleNotePublishingService) {
        this.singleNotePublishingService = singleNotePublishingService;
    }

    public record PublishParameters(String topic, Long draftId) {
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
        return new SkillMetadata(CODE, "小红书发布", "生成单篇小红书图文笔记草稿，确认后发布到小红书",
                Map.of(ACTION_PREPARE, RiskLevel.GENERATE, ACTION_PUBLISH, RiskLevel.WRITE));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session, PublishParameters parameters) {
        return switch (session.actionCode()) {
            case ACTION_PREPARE -> prepareNote(context, session, parameters);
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
        return new PublishParameters(
                stringValue(source.get("topic"), topicFromText(text)),
                longValue(source.get("draftId")));
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if (!ACTION_PREPARE.equals(actionCode)) {
            return List.of();
        }
        return List.of(new ExpectedInputSchema("topic", FieldType.FREE_TEXT, true,
                null, null, List.of(), "请告诉我这篇小红书笔记的主题"));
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
