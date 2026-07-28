package com.example.ilinkbot.scheduler;

import com.example.ilinkbot.service.reminder.ReminderDispatchService;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "reminder.enabled", havingValue = "true", matchIfMissing = true)
public class ReminderPushScheduler {

    private final ReminderDispatchService reminderDispatchService;
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicInteger activeScans = new AtomicInteger();

    @Scheduled(
            fixedDelayString = "${reminder.scan-interval:60s}",
            initialDelayString = "${reminder.scan-initial-delay:10s}",
            scheduler = "reminderTaskScheduler"
    )
    public void scanAndPushExpiredReminder() {
        if (!accepting.get()) {
            return;
        }
        activeScans.incrementAndGet();
        try {
            int dispatched = reminderDispatchService.dispatchDueReminders();
            if (dispatched > 0) {
                log.info("Reminder scan completed dispatched={}", dispatched);
            }
        } finally {
            activeScans.decrementAndGet();
        }
    }

    @PreDestroy
    public void stopGracefully() {
        if (!accepting.compareAndSet(true, false)) {
            return;
        }
        long deadline = System.nanoTime() + reminderDispatchService.shutdownTimeoutNanos();
        while (activeScans.get() > 0 && System.nanoTime() < deadline) {
            try {
                Thread.sleep(50L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        int released = reminderDispatchService.releaseProcessingForShutdown();
        log.info("Reminder scheduler stopped activeScans={} releasedProcessing={}",
                activeScans.get(), released);
    }
}
