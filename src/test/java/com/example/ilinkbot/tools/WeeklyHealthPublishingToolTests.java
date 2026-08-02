package com.example.ilinkbot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.service.chat.AgentChatService;
import com.example.ilinkbot.service.weekly.WeeklyHealthPublishingService;
import com.example.ilinkbot.tools.blogger.WeeklyHealthPublishingTool;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

class WeeklyHealthPublishingToolTests {

    /** Mentioning publishing in the first request must still stop at menu preview. */
    @Test
    void firstPublishingRequestOnlyPreparesMenu() {
        WeeklyHealthPublishingService service = mock(WeeklyHealthPublishingService.class);
        WeeklyHealthPublishingTool tool = new WeeklyHealthPublishingTool(service);
        WeeklyWorkflowResult expected = result("AWAITING_CONFIRMATION");
        when(service.prepare(eq("wx-user"), eq(1), eq(new BigDecimal("200")), eq("不吃辣"),
                eq("2026-08-03"), eq("20:00"), eq(false))).thenReturn(expected);
        ToolContext context = new ToolContext(Map.of(
                "userId", "wx-user",
                AgentChatService.CURRENT_MESSAGE_CONTEXT_KEY,
                "生成一周菜单，1人，预算200元，不吃辣，每天20:00发布到小红书"));

        WeeklyWorkflowResult actual = tool.prepareWeeklyHealthPlan(
                1, new BigDecimal("200"), "不吃辣", "2026-08-03", "20:00", false, context);

        assertThat(actual.status()).isEqualTo("AWAITING_CONFIRMATION");
        verify(service, never()).startPublishing(anyString(), any(), any(), any(), any(), any(), anyBoolean());
    }

    /** Follow-up menu changes delegate to the adjustment gate without publishing. */
    @Test
    void adjustmentUsesPendingPlan() {
        WeeklyHealthPublishingService service = mock(WeeklyHealthPublishingService.class);
        WeeklyHealthPublishingTool tool = new WeeklyHealthPublishingTool(service);
        when(service.adjust("wx-user", 8L, "把周三换成鸡胸肉"))
                .thenReturn(result("AWAITING_CONFIRMATION"));

        WeeklyWorkflowResult actual = tool.adjustWeeklyHealthPlan(8L, "把周三换成鸡胸肉",
                new ToolContext(Map.of("userId", "wx-user")));

        assertThat(actual.status()).isEqualTo("AWAITING_CONFIRMATION");
        verify(service).adjust("wx-user", 8L, "把周三换成鸡胸肉");
        verify(service, never()).confirm(anyString(), any(), any(), any());
    }

    private WeeklyWorkflowResult result(String status) {
        return new WeeklyWorkflowResult(true, "WEEKLY_PLAN", status, 2L, 8L,
                "2026-08-03", null, null, new BigDecimal("200"), true, 7,
                List.of(), List.of(), List.of(), null, "请确认菜单");
    }
}
