package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.service.weekly.WeeklyHealthPublishingService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WeeklyPublishSkillTests {

    private final WeeklyHealthPublishingService publishingService =
            mock(WeeklyHealthPublishingService.class);
    private final WeeklyPublishSkill skill = new WeeklyPublishSkill(publishingService);
    private final ClockProvider clock = new ClockProvider();
    private RequestContext context;

    @BeforeEach
    void setUp() {
        context = new RequestContext("u1", 1L, "conv1", "WECHAT", "bot", "zh-CN", "Asia/Shanghai",
                "req", "trc", "帮我安排一周菜单", Instant.now(), true, List.of(), List.of(), null);
    }

    @Test
    void prepareSuccessRequiresConfirmationBeforePublish() {
        when(publishingService.prepare(eq("u1"), eq(3), eq(new BigDecimal("700")), eq("不吃辣"),
                eq("2026-08-03"), eq("20:00"), eq(false), eq(List.of()))).thenReturn(previewResult());
        SkillResult<?> prepared = skill.handle(context, session("PREPARE_WEEKLY_PLAN"),
                new WeeklyPublishSkill.WeeklyParameters(3, new BigDecimal("700"), "不吃辣",
                        "2026-08-03", "20:00", false, null, null));
        assertThat(prepared.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        ActionPreview preview = prepared.preview();
        assertThat(preview.actionCode()).isEqualTo("CONFIRM_WEEKLY_PUBLISH");
        verify(publishingService, never()).confirm(any(), any(), any(), any());
    }

    @Test
    void executeConfirmedPublishes() {
        WeeklyWorkflowResult confirmed = new WeeklyWorkflowResult(true, "CONFIRM", "PREPARING", 7L, 5L,
                null, null, null, null, false, 7, List.of(), List.of(), List.of(), null,
                "已确认，正在后台生成七篇内容并安排定时发布");
        when(publishingService.confirm(eq("u1"), eq(5L), eq(true), eq("20:00")))
                .thenReturn(confirmed);
        SkillResult<?> result = skill.executeConfirmed(context, session("PREPARE_WEEKLY_PLAN"),
                new WeeklyPublishSkill.WeeklyParameters(3, new BigDecimal("700"), "不吃辣",
                        "2026-08-03", "20:00", false, 5L, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(publishingService).confirm("u1", 5L, true, "20:00");
    }

    @Test
    void missingRequiredFieldsAskForInput() {
        when(publishingService.prepare(eq("u1"), eq(null), eq(null), eq(null), eq(null), eq(null),
                eq(false), eq(List.of()))).thenReturn(WeeklyWorkflowResult.failure("PREPARE",
                        "MISSING_REQUIRED_FIELDS", "请补充人数、预算和周一日期（YYYY-MM-DD）",
                        List.of("peopleCount", "budget", "weekStart")));
        SkillResult<?> result = skill.handle(context, session("PREPARE_WEEKLY_PLAN"),
                new WeeklyPublishSkill.WeeklyParameters(null, null, null, null, null, false,
                        null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        verify(publishingService, never()).confirm(any(), any(), any(), any());
    }

    @Test
    void spokenPantryFromUserTextIsPassedToGeneration() {
        when(publishingService.prepare(eq("u1"), eq(3), eq(new BigDecimal("700")), eq("不吃辣"),
                eq("2026-08-03"), eq("20:00"), eq(false),
                eq(List.of("鸡胸肉", "西兰花")))).thenReturn(previewResult());
        SkillSession session = session("PREPARE_WEEKLY_PLAN", Map.of(
                "userText", "冰箱还有鸡胸肉、西兰花，帮我排一周菜单"));
        SkillResult<?> prepared = skill.handle(context, session,
                new WeeklyPublishSkill.WeeklyParameters(3, new BigDecimal("700"), "不吃辣",
                        "2026-08-03", "20:00", false, null, null));
        assertThat(prepared.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        verify(publishingService).prepare("u1", 3, new BigDecimal("700"), "不吃辣",
                "2026-08-03", "20:00", false, List.of("鸡胸肉", "西兰花"));
    }

    @Test
    void adjustAndStatusRouteThroughService() {
        when(publishingService.adjust(eq("u1"), eq(null), eq("周三改成鸡胸肉")))
                .thenReturn(previewResult());
        SkillResult<?> adjusted = skill.handle(context, session("ADJUST_WEEKLY_PLAN"),
                new WeeklyPublishSkill.WeeklyParameters(null, null, null, null, null, false,
                        null, "周三改成鸡胸肉"));
        assertThat(adjusted.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);

        when(publishingService.status(eq("u1"), eq(null)))
                .thenReturn(new WeeklyWorkflowResult(true, "STATUS", "AWAITING_CONFIRMATION", 7L, 5L,
                        "2026-08-03", null, null, null, false, 7, List.of(), List.of(), List.of(),
                        null, null));
        SkillResult<?> status = skill.handle(context, session("VIEW_WEEKLY_STATUS"),
                new WeeklyPublishSkill.WeeklyParameters(null, null, null, null, null, false,
                        null, null));
        assertThat(status.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(status.userMessage()).contains("AWAITING_CONFIRMATION");
    }

    @Test
    void fromParametersParsesFullWidthColonPublishTime() {
        WeeklyPublishSkill.WeeklyParameters parsed = skill.fromParameters(Map.of(
                "userText", "请生成从2026-08-10开始的一周健康菜单，1个人，预算700元，每天20：00定时发布到小红书"));
        assertThat(parsed.publishTime()).isEqualTo("20:00");
    }

    @Test
    void fromParametersCapturesDietaryPreferences() {
        WeeklyPublishSkill.WeeklyParameters parsed = skill.fromParameters(Map.of(
                "userText", "请生成一周健康菜单，1个人，预算500元，特别喜欢吃辣，海鲜牛羊肉要多，每天不一样"));
        assertThat(parsed.dietaryRestrictions())
                .contains("喜欢吃辣")
                .contains("海鲜牛羊肉要多")
                .contains("每天不一样");
    }

    @Test
    void confirmFailureCarriesUserVisibleMessage() {
        when(publishingService.confirm(eq("u1"), eq(5L), eq(true), eq(null)))
                .thenReturn(WeeklyWorkflowResult.failure("CONFIRM", "PUBLISH_TIME_REQUIRED",
                        "请提供每天发布时间，例如 20:00", List.of("publishTime")));
        SkillResult<?> result = skill.executeConfirmed(context, session("PREPARE_WEEKLY_PLAN"),
                new WeeklyPublishSkill.WeeklyParameters(3, new BigDecimal("700"), "不吃辣",
                        "2026-08-03", null, false, 5L, null));
        assertThat(result.status()).isEqualTo(SkillStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo("PUBLISH_TIME_REQUIRED");
        assertThat(result.userMessage()).isEqualTo("请提供每天发布时间，例如 20:00");
    }

    @Test
    void cancelActionCancelsTask() {
        WeeklyWorkflowResult cancelled = new WeeklyWorkflowResult(true, "CANCEL", "CANCELLED", 7L, 5L,
                null, null, null, null, false, 0, List.of(), List.of(), List.of(), null,
                "已取消周计划发布（任务编号 7）");
        when(publishingService.cancel(eq("u1"), eq(5L))).thenReturn(cancelled);
        SkillResult<?> result = skill.handle(context, session("CANCEL_WEEKLY_PUBLISH"),
                new WeeklyPublishSkill.WeeklyParameters(null, null, null, null, null, false,
                        5L, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(result.userMessage()).contains("已取消");
        verify(publishingService).cancel("u1", 5L);
    }

    @Test
    void cancelWithoutPlanIdFallsBackToLatestTask() {
        WeeklyWorkflowResult cancelled = new WeeklyWorkflowResult(true, "CANCEL", "CANCELLED", 7L, 5L,
                null, null, null, null, false, 0, List.of(), List.of(), List.of(), null,
                "已取消周计划发布（任务编号 7）");
        when(publishingService.cancel(eq("u1"), eq(null))).thenReturn(cancelled);
        SkillResult<?> result = skill.handle(context, session("CANCEL_WEEKLY_PUBLISH"),
                new WeeklyPublishSkill.WeeklyParameters(null, null, null, null, null, false,
                        null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(publishingService).cancel("u1", null);
    }

    @Test
    void prepareConfirmPreviewCarriesTaskIdentity() {
        WeeklyWorkflowResult status = new WeeklyWorkflowResult(true, "STATUS", "AWAITING_CONFIRMATION",
                7L, 5L, "2026-08-03", null, null, null, false, 7,
                List.of(), List.of(), List.of(), null, null);
        when(publishingService.status(eq("u1"), eq(5L))).thenReturn(status);

        SkillResult<?> result = skill.handle(context, session("CONFIRM_WEEKLY_PUBLISH"),
                new WeeklyPublishSkill.WeeklyParameters(3, new BigDecimal("700"), "不吃辣",
                        "2026-08-03", "20:00", false, 5L, null));

        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        assertThat(result.preview().after())
                .containsEntry("weeklyPlanId", 5L)
                .containsEntry("taskId", 7L);
    }

    private WeeklyWorkflowResult previewResult() {
        return new WeeklyWorkflowResult(true, "PREPARE", "AWAITING_CONFIRMATION", 7L, 5L,
                "2026-08-03", BigDecimal.valueOf(1500), BigDecimal.valueOf(600),
                BigDecimal.valueOf(700), true, 7, List.of(), List.of(), List.of(), null, null);
    }

    private SkillSession session(String action) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "WEEKLY_PUBLISH", 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(), null, "topic", Map.of(), List.of(), null, null, 1, now.plusSeconds(3600), now, now, 0);
    }

    private SkillSession session(String action, Map<String, Object> collected) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "WEEKLY_PUBLISH", 1, action,
                SkillSessionState.ACTIVE, collected, List.of(), List.of(), null, "topic", Map.of(), List.of(), null, null, 1, now.plusSeconds(3600), now, now, 0);
    }
}
