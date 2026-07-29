package com.example.ilinkbot.tools.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.model.reminder.ReminderRequest;
import com.example.ilinkbot.service.reminder.ReminderService;
import com.example.ilinkbot.tools.DateTool;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

class ReminderToolTests {

    @Test
    void createsReminderWithResolvedOffsetTimeAndUserContext() {
        DateTool dateTool = mock(DateTool.class);
        ReminderService reminderService = mock(ReminderService.class);
        when(dateTool.resolveDate("3分钟后"))
                .thenReturn(DateResult.success("3分钟后", "2026-07-28", "星期二", "Asia/Shanghai"));
        when(reminderService.createReminder(eq("wx-user"), eq("喝水"), any(OffsetDateTime.class), eq("一杯水")))
                .thenReturn("rid-1");
        ReminderTool tool = new ReminderTool(dateTool, reminderService);
        ReminderRequest request = new ReminderRequest();
        request.setTitle("喝水");
        request.setRemindAt("3分钟后");
        request.setContent("一杯水");

        var response = tool.createReminder(request, new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getReminderId()).isEqualTo("rid-1");
        verify(reminderService).createReminder(eq("wx-user"), eq("喝水"), any(OffsetDateTime.class), eq("一杯水"));
    }

    @Test
    void cancellationPassesUserIdToService() {
        ReminderService reminderService = mock(ReminderService.class);
        when(reminderService.cancelReminder("wx-user", "rid-1")).thenReturn(true);
        ReminderTool tool = new ReminderTool(mock(DateTool.class), reminderService);

        var response = tool.cancelReminder("rid-1", new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isTrue();
        verify(reminderService).cancelReminder("wx-user", "rid-1");
    }

    @Test
    void rejectsMissingUserContext() {
        ReminderTool tool = new ReminderTool(mock(DateTool.class), mock(ReminderService.class));

        assertThatThrownBy(() -> tool.listReminders(new ToolContext(Map.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId");
    }
}
