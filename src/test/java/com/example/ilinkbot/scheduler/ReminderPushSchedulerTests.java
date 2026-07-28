package com.example.ilinkbot.scheduler;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.service.reminder.ReminderDispatchService;
import org.junit.jupiter.api.Test;

class ReminderPushSchedulerTests {

    @Test
    void shutdownStopsNewScansAndReleasesProcessingRows() {
        ReminderDispatchService dispatchService = mock(ReminderDispatchService.class);
        when(dispatchService.shutdownTimeoutNanos()).thenReturn(0L);
        ReminderPushScheduler scheduler = new ReminderPushScheduler(dispatchService);

        scheduler.stopGracefully();
        scheduler.scanAndPushExpiredReminder();

        verify(dispatchService).releaseProcessingForShutdown();
        verify(dispatchService, org.mockito.Mockito.never()).dispatchDueReminders();
    }
}
