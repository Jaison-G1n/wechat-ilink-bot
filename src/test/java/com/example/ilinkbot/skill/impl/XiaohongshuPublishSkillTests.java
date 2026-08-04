package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.blogger.SingleNoteWorkflowResult;
import com.example.ilinkbot.service.blogger.SingleNotePublishingService;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class XiaohongshuPublishSkillTests {

    private final SingleNotePublishingService service = mock(SingleNotePublishingService.class);
    private final XiaohongshuPublishSkill skill = new XiaohongshuPublishSkill(service);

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
    }

    private SkillSession session(String action, Map<String, Object> preview) {
        return new SkillSession(
                "s1", 1L, "conv-1", XiaohongshuPublishSkill.CODE, 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(),
                null, null, preview, null, null, 1,
                Instant.now().plusSeconds(3600), Instant.now(), Instant.now(), 1);
    }

    @Test
    void prepareWithoutTopicAsksForInput() {
        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_PREPARE, Map.of()),
                new XiaohongshuPublishSkill.PublishParameters(null, null));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        assertThat(result.missingFields()).isNotEmpty();
    }

    @Test
    void prepareSuccessReturnsConfirmationPreviewWithDraftId() {
        SkillResult<?> result = skill.handle(context,
                session(XiaohongshuPublishSkill.ACTION_PREPARE, Map.of()),
                new XiaohongshuPublishSkill.PublishParameters("减脂早餐", null));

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
                new XiaohongshuPublishSkill.PublishParameters("减脂早餐", null));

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
                new XiaohongshuPublishSkill.PublishParameters("减脂早餐", null));

        assertThat(result.status()).isEqualTo(SkillStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo("XHS_MCP_TIMEOUT");
    }
}
