package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.blogger.SingleNoteWorkflowResult;
import com.example.ilinkbot.model.content.dto.DraftEditRequest;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.service.blogger.SingleNotePublishingService;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class XiaohongshuPublishSkillTests {

    private final SingleNotePublishingService service = mock(SingleNotePublishingService.class);
    private final PublishDraftService publishDraftService = mock(PublishDraftService.class);
    private final XiaohongshuPublishSkill skill =
            new XiaohongshuPublishSkill(service, publishDraftService);

    private final RequestContext context = new RequestContext(
            "wx-user", 1L, "conv-1", "wechat", "wechat-ilink-bot", "zh", "Asia/Shanghai",
            "req-1", "trace-1", "发到小红书：减脂早餐", Instant.now(), true,
            List.of(), List.of(), null);

    @BeforeEach
    void setUp() {
        when(service.prepare("wx-user", "减脂早餐")).thenReturn(new SingleNoteWorkflowResult(
                true, "PREPARE_TEST_NOTE", "READY_FOR_CONFIRMATION", 88L,
                "减脂早餐日记", "今天的减脂早餐分享", List.of("减脂", "早餐"), 1, null, null));
        when(service.confirm("wx-user", 88L, true)).thenReturn(new SingleNoteWorkflowResult(
                true, "CONFIRM_TEST_NOTE", "PUBLISHED", 88L,
                "减脂早餐日记", "今天的减脂早餐分享", List.of("减脂", "早餐"), 1, null, null));
        when(publishDraftService.getDraft("wx-user", 88L)).thenReturn(draftResult("减脂早餐日记"));
    }

    private DraftResult draftResult(String title) {
        return DraftResult.success(88L, null, title, "今天的减脂早餐分享",
                List.of("减脂", "早餐"), "健康生活分享", "GENERATING", "XIAOHONGSHU",
                null, null, null, null, List.of(new DraftResult.DraftMediaItem(1L, "http://img/1", "p1", "IMAGE", 0)),
                "2026-08-04T10:00:00+08:00", "2026-08-04T10:00:00+08:00");
    }

    private SkillSession session(String action, Map<String, Object> preview) {
        return new SkillSession(
                "s1", 1L, "conv-1", XiaohongshuPublishSkill.CODE, 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(),
                null, null, preview, List.of(), null, null, 1,
                Instant.now().plusSeconds(3600), Instant.now(), Instant.now(), 1);
    }

    @Test
    void prepareWithoutTopicAsksForInput() {
        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_PREPARE, Map.of()),
                new XiaohongshuPublishSkill.PublishParameters(null, null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        assertThat(result.missingFields()).isNotEmpty();
    }

    @Test
    void prepareSuccessReturnsConfirmationPreviewWithDraftId() {
        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_PREPARE, Map.of()),
                new XiaohongshuPublishSkill.PublishParameters("减脂早餐", null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        assertThat(result.preview()).isNotNull();
        assertThat(result.preview().after()).containsEntry("draftId", 88L);
        assertThat(result.userMessage()).contains("确认发布");
        verify(service).prepare("wx-user", "减脂早餐");
    }

    @Test
    void executeConfirmedPublishesUsingPreviewDraftId() {
        SkillResult<?> result = skill.executeConfirmed(context,
                session(XiaohongshuPublishSkill.ACTION_PREPARE, Map.of("draftId", 88L)),
                new XiaohongshuPublishSkill.PublishParameters("减脂早餐", null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(result.userMessage()).contains("已发布");
        verify(service).confirm("wx-user", 88L, true);
    }

    @Test
    void executeConfirmedReturnsFailureWhenPublishFails() {
        when(service.confirm(anyString(), anyLong(), anyBoolean())).thenReturn(
                new SingleNoteWorkflowResult(false, "CONFIRM_TEST_NOTE", "FAILED", 88L,
                        null, null, List.of(), 0, "XHS_MCP_TIMEOUT", "MCP 超时"));

        SkillResult<?> result = skill.executeConfirmed(context,
                session(XiaohongshuPublishSkill.ACTION_PREPARE, Map.of("draftId", 88L)),
                new XiaohongshuPublishSkill.PublishParameters("减脂早餐", null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo("XHS_MCP_TIMEOUT");
    }

    @Test
    void updateTitleRefreshesPreviewAndKeepsConfirmation() {
        when(publishDraftService.editDraft(eq("wx-user"), eq(88L), any(DraftEditRequest.class)))
                .thenReturn(draftResult("新标题"));
        when(publishDraftService.getDraft("wx-user", 88L)).thenReturn(draftResult("新标题"));

        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_UPDATE_TITLE, Map.of("draftId", 88L)),
                new XiaohongshuPublishSkill.PublishParameters(null, null, "新标题", List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        assertThat(result.preview().after()).containsEntry("title", "新标题");
        assertThat(result.userMessage()).contains("确认发布");
        ArgumentCaptor<DraftEditRequest> captor = ArgumentCaptor.forClass(DraftEditRequest.class);
        verify(publishDraftService).editDraft(eq("wx-user"), eq(88L), captor.capture());
        assertThat(captor.getValue().title()).isEqualTo("新标题");
    }

    @Test
    void updateFieldWithoutValueAsksForInput() {
        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_UPDATE_BODY, Map.of("draftId", 88L)),
                new XiaohongshuPublishSkill.PublishParameters(null, null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        assertThat(result.missingFields()).extracting(f -> f.field()).contains("value");
        verify(publishDraftService, never()).editDraft(anyString(), anyLong(), any());
    }

    @Test
    void regenerateBodyCallsAiRegenerate() {
        when(publishDraftService.regenerateField(eq("wx-user"), eq(88L), any(DraftRegenerateRequest.class)))
                .thenReturn(draftResult("减脂早餐日记"));

        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_REGENERATE_BODY, Map.of("draftId", 88L)),
                new XiaohongshuPublishSkill.PublishParameters(null, null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        ArgumentCaptor<DraftRegenerateRequest> captor = ArgumentCaptor.forClass(DraftRegenerateRequest.class);
        verify(publishDraftService).regenerateField(eq("wx-user"), eq(88L), captor.capture());
        assertThat(captor.getValue().fields()).containsExactly("body");
    }

    @Test
    void viewNoteReturnsConfirmationWithPreview() {
        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_VIEW, Map.of("draftId", 88L)),
                new XiaohongshuPublishSkill.PublishParameters(null, null, null, List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        assertThat(result.preview().after()).containsEntry("title", "减脂早餐日记");
        assertThat(result.preview().after()).containsEntry("mediaCount", 1);
    }

    @Test
    void editWithoutAnyDraftFailsWithDraftIdMissing() {
        when(service.status("wx-user", null)).thenReturn(new SingleNoteWorkflowResult(
                false, "STATUS_TEST_NOTE", "FAILED", null, null, null, List.of(), 0, "NOT_FOUND", "没有草稿"));

        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_UPDATE_TITLE, Map.of()),
                new XiaohongshuPublishSkill.PublishParameters(null, null, "新标题", List.of()));

        assertThat(result.status()).isEqualTo(SkillStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo("DRAFT_ID_MISSING");
        verify(publishDraftService, never()).editDraft(anyString(), anyLong(), any());
    }

    @Test
    void fromParametersParsesEditValueAndTopics() {
        XiaohongshuPublishSkill.PublishParameters title = skill.fromParameters(
                Map.of("userText", "把标题改成减脂早餐"));
        assertThat(title.editValue()).isEqualTo("减脂早餐");

        XiaohongshuPublishSkill.PublishParameters body = skill.fromParameters(
                Map.of("userText", "正文改为：健康饮食分享"));
        assertThat(body.editValue()).isEqualTo("健康饮食分享");

        XiaohongshuPublishSkill.PublishParameters topics = skill.fromParameters(
                Map.of("userText", "话题改成 减脂、早餐"));
        assertThat(topics.topicTags()).containsExactly("减脂", "早餐");
    }
}
