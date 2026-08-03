package com.example.ilinkbot.tools.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.reminder.ReminderRequest;
import com.example.ilinkbot.service.reminder.ReminderService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ToolContext;

class ReminderToolTests {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Test
    void createsReminderWithRelativeTimeAndUserContext() {
        ReminderService reminderService = mock(ReminderService.class);
        when(reminderService.createReminder(eq("wx-user"), eq("喝水"), any(OffsetDateTime.class), eq("一杯水")))
                .thenReturn("rid-1");
        ReminderTool tool = new ReminderTool(reminderService);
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
    void parsesHhMmAsTodayAtThatClockTime() {
        ReminderService reminderService = mock(ReminderService.class);
        when(reminderService.createReminder(eq("wx-user"), eq("吃药"), any(OffsetDateTime.class), eq("")))
                .thenReturn("rid-2");
        ReminderTool tool = new ReminderTool(reminderService);
        ReminderRequest request = new ReminderRequest();
        request.setTitle("吃药");
        request.setContent("");
        String futureTime = OffsetDateTime.now(ZONE).plusHours(1)
                .format(DateTimeFormatter.ofPattern("HH:mm"));
        request.setRemindAt(futureTime);

        var response = tool.createReminder(request, new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isTrue();
        ArgumentCaptor<OffsetDateTime> captor = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(reminderService).createReminder(eq("wx-user"), eq("吃药"), captor.capture(), eq(""));
        assertThat(captor.getValue().toLocalDate()).isEqualTo(LocalDate.now(ZONE));
        assertThat(captor.getValue().toLocalTime()).isEqualTo(LocalTime.parse(futureTime));
    }

    @Test
    void rejectsDateOnlyRemindAtInsteadOfDefaultingToMidnight() {
        ReminderService reminderService = mock(ReminderService.class);
        ReminderTool tool = new ReminderTool(reminderService);
        ReminderRequest request = new ReminderRequest();
        request.setTitle("喝水");
        request.setRemindAt("2026-08-03");

        var response = tool.createReminder(request, new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.getMessage()).contains("无法解析提醒时间");
        verify(reminderService, never()).createReminder(any(), any(), any(OffsetDateTime.class), any());
    }

    @Test
    void rejectsPastHhMmRemindAt() {
        ReminderService reminderService = mock(ReminderService.class);
        ReminderTool tool = new ReminderTool(reminderService);
        ReminderRequest request = new ReminderRequest();
        request.setTitle("喝水");
        String past = OffsetDateTime.now(ZONE).minusMinutes(5)
                .format(DateTimeFormatter.ofPattern("HH:mm"));
        request.setRemindAt(past);

        var response = tool.createReminder(request, new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.getMessage()).contains("已过");
    }

    @Test
    void rejectsUnparseableRemindAt() {
        ReminderService reminderService = mock(ReminderService.class);
        ReminderTool tool = new ReminderTool(reminderService);
        ReminderRequest request = new ReminderRequest();
        request.setTitle("喝水");
        request.setRemindAt("下午三点");

        var response = tool.createReminder(request, new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.getMessage()).contains("无法解析提醒时间");
    }

    @Test
    void cancellationPassesUserIdToService() {
        ReminderService reminderService = mock(ReminderService.class);
        when(reminderService.cancelReminder("wx-user", "rid-1")).thenReturn(true);
        ReminderTool tool = new ReminderTool(reminderService);

        var response = tool.cancelReminder("rid-1", new ToolContext(Map.of("userId", "wx-user")));

        assertThat(response.isSuccess()).isTrue();
        verify(reminderService).cancelReminder("wx-user", "rid-1");
    }

    @Test
    void rejectsMissingUserContext() {
        ReminderTool tool = new ReminderTool(mock(ReminderService.class));

        assertThatThrownBy(() -> tool.listReminders(new ToolContext(Map.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId");
    }
}
