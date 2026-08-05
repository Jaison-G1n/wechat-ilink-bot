package com.example.ilinkbot.scheduler;

import com.example.ilinkbot.context.EphemeralContextStore;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每小时清理一次已过期的临时上下文，避免过期行堆积。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EphemeralContextCleanupScheduler {

    private final EphemeralContextStore ephemeralContextStore;

    @Scheduled(
            fixedDelayString = "${ephemeral-context.cleanup-interval:1h}",
            initialDelayString = "${ephemeral-context.cleanup-initial-delay:5m}",
            scheduler = "reminderTaskScheduler"
    )
    public void cleanupExpiredContexts() {
        int deleted = ephemeralContextStore.deleteExpired(Instant.now());
        if (deleted > 0) {
            log.info("Ephemeral context cleanup deleted={}", deleted);
        }
    }
}
