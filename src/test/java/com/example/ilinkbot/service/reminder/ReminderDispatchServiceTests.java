package com.example.ilinkbot.service.reminder;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.ReminderProperties;
import com.example.ilinkbot.db.enums.ReminderStatus;
import com.example.ilinkbot.db.model.ReminderRecord;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReminderDispatchServiceTests {

    @Test
    void marksReminderSentOnlyAfterWechatAcceptsMessage() {
        ReminderService reminderService = mock(ReminderService.class);
        WechatInteractionService wechat = mock(WechatInteractionService.class);
        ReminderProperties properties = new ReminderProperties();
        ReminderRecord record = record("dispatch-user", "提醒喝水");
        when(reminderService.claimDueReminders(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(List.of(record));
        when(wechat.sendTextWithResult(org.mockito.ArgumentMatchers.eq("dispatch-user"),
                org.mockito.ArgumentMatchers.anyString())).thenReturn(true);

        new ReminderDispatchService(reminderService, properties, wechat).dispatchDueReminders();

        verify(reminderService).markSent(org.mockito.ArgumentMatchers.eq(record.id()),
                org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(reminderService, org.mockito.Mockito.never()).markFailed(record.id());
    }

    @Test
    void releasesReminderWhenWechatRejectsMessage() {
        ReminderService reminderService = mock(ReminderService.class);
        WechatInteractionService wechat = mock(WechatInteractionService.class);
        ReminderProperties properties = new ReminderProperties();
        ReminderRecord record = record("dispatch-user-failed", "发送失败");
        when(reminderService.claimDueReminders(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(List.of(record));
        when(wechat.sendTextWithResult(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString())).thenReturn(false);

        new ReminderDispatchService(reminderService, properties, wechat).dispatchDueReminders();

        verify(reminderService).markFailed(record.id());
        org.mockito.Mockito.verify(reminderService, org.mockito.Mockito.never()).markSent(
                org.mockito.ArgumentMatchers.eq(record.id()), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void skipsCycleWhenClaimFailsDueToDatabaseContention() {
        ReminderService reminderService = mock(ReminderService.class);
        WechatInteractionService wechat = mock(WechatInteractionService.class);
        ReminderProperties properties = new ReminderProperties();
        when(reminderService.claimDueReminders(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new org.springframework.jdbc.UncategorizedSQLException(
                        "locked", "SQLITE_BUSY", new java.sql.SQLException("database is locked")));

        int dispatched = new ReminderDispatchService(reminderService, properties, wechat)
                .dispatchDueReminders();

        assertThat(dispatched).isZero();
        verify(wechat, never()).sendTextWithResult(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    private ReminderRecord record(String userId, String title) {
        OffsetDateTime now = OffsetDateTime.now(ZoneId.of("Asia/Shanghai"));
        return new ReminderRecord("rid-" + userId, 1L, userId, title, "内容", now,
                ReminderStatus.PROCESSING, now, null, now.plusMinutes(5));
    }
}
