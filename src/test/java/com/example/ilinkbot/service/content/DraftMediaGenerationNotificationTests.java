package com.example.ilinkbot.service.content;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DraftMediaGenerationNotificationTests {

    private BotUserResolver userResolver;
    private DailyContentPlanRepository dailyRepository;
    private WechatInteractionService wechatInteractionService;
    private DraftMediaGenerationService service;

    /** Creates only the collaborators used by the notification decision. */
    @BeforeEach
    void setUp() {
        userResolver = mock(BotUserResolver.class);
        dailyRepository = mock(DailyContentPlanRepository.class);
        wechatInteractionService = mock(WechatInteractionService.class);
        service = new DraftMediaGenerationService(userResolver, dailyRepository, null, null,
                null, null, wechatInteractionService, null);
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
    }

    /** Single-note test drafts still ask the user to confirm immediate publishing. */
    @Test
    void notifiesForSingleTestDraft() {
        DailyContentPlanRecord daily = mock(DailyContentPlanRecord.class);
        when(daily.uniqueKey()).thenReturn("single_test_note_123");
        when(dailyRepository.findByIdAndUserId(21L, 7L)).thenReturn(Optional.of(daily));
        when(wechatInteractionService.sendTextWithResult("wx-user", confirmationNotice()))
                .thenReturn(true);

        service.notifyMediaReady("wx-user", draft(21L), 3);

        verify(wechatInteractionService).sendTextWithResult("wx-user", confirmationNotice());
    }

    /** Weekly publishing drafts do not emit a redundant confirmation prompt. */
    @Test
    void skipsNotificationForWeeklyDraft() {
        DailyContentPlanRecord daily = mock(DailyContentPlanRecord.class);
        when(daily.uniqueKey()).thenReturn("wechat_weekly_content_18_2026-08-03");
        when(dailyRepository.findByIdAndUserId(21L, 7L)).thenReturn(Optional.of(daily));

        service.notifyMediaReady("wx-user", draft(21L), 3);

        verify(wechatInteractionService, never()).sendTextWithResult(
                eq("wx-user"), anyString());
    }

    private DraftResult draft(long dailyContentPlanId) {
        return DraftResult.success(9L, dailyContentPlanId, "title", "body", List.of(),
                "cover", "GENERATING", "XIAOHONGSHU", "", "", null, null,
                List.of(), "", "");
    }

    private String confirmationNotice() {
        return "配图已生成（共3张），可以确认发布了。\n回复“确认立即发布”即可发布到小红书。";
    }
}
