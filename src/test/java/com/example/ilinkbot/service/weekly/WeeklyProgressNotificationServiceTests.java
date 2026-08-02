package com.example.ilinkbot.service.weekly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.PendingWechatNotificationRecord;
import com.example.ilinkbot.db.repository.content.PendingWechatNotificationRepository;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WeeklyProgressNotificationServiceTests {

    @Mock
    private BotUserResolver userResolver;

    @Mock
    private PendingWechatNotificationRepository repository;

    @Mock
    private WechatInteractionService wechatInteractionService;

    private WeeklyProgressNotificationService service;

    /** Creates a fresh service around mocks before every behavior test. */
    @BeforeEach
    void setUp() {
        service = new WeeklyProgressNotificationService(userResolver, repository, wechatInteractionService);
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
    }

    /** A successful proactive reply must not create a pending database record. */
    @Test
    void sendsImmediatelyWhileContextIsValid() {
        when(repository.existsForTask(11L)).thenReturn(false);
        when(wechatInteractionService.sendTextWithResult("wx-user", "progress")).thenReturn(true);

        assertThat(service.sendOrQueue("wx-user", 11L, "progress")).isTrue();

        verify(repository, never()).upsert(7L, 11L, "progress");
    }

    /** Two failed attempts store one latest notification and stop further token reuse. */
    @Test
    void queuesAfterLimitedRetryAndOnlyUpdatesWhilePending() {
        when(repository.existsForTask(11L)).thenReturn(false, true);
        when(wechatInteractionService.sendTextWithResult("wx-user", "first")).thenReturn(false);

        assertThat(service.sendOrQueue("wx-user", 11L, "first")).isFalse();
        assertThat(service.sendOrQueue("wx-user", 11L, "latest")).isFalse();

        verify(wechatInteractionService, times(2)).sendTextWithResult("wx-user", "first");
        verify(wechatInteractionService, never()).sendTextWithResult("wx-user", "latest");
        verify(repository).upsert(7L, 11L, "first");
        verify(repository).upsert(7L, 11L, "latest");
    }

    /** A new inbound context removes a queued notification only after delivery succeeds. */
    @Test
    void flushesLatestNotificationAfterNewInboundMessage() {
        PendingWechatNotificationRecord pending =
                new PendingWechatNotificationRecord(3L, 7L, 11L, "latest");
        when(repository.findByUserId(7L, 3)).thenReturn(List.of(pending));
        when(wechatInteractionService.sendTextWithResult("wx-user", "latest")).thenReturn(true);

        service.flushPending("wx-user");

        verify(repository).delete(3L);
    }
}
