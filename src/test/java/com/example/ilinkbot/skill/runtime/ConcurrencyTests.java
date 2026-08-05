package com.example.ilinkbot.skill.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.repository.skill.SkillConfirmationRepository;
import com.example.ilinkbot.db.repository.skill.SkillIdempotencyRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationRuntime;
import com.example.ilinkbot.skill.runtime.idempotency.IdempotencyRuntime;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConcurrencyTests {

    @TempDir
    Path tempDir;

    @Test
    void concurrentConfirmationConsumptionSucceedsExactlyOnce() throws Exception {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "concurrent-confirm.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        ClockProvider clock = SkillRuntimeTestSupport.clock();
        ConfirmationRuntime runtime = new ConfirmationRuntime(
                new SkillConfirmationRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock);
        var record = runtime.create("session-1", 1L, "SKILL", "WRITE_ACTION", "hash", 1, 1,
                Duration.ofMinutes(10));

        AtomicInteger successes = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures = List.of(
                    executor.submit(() -> {
                        start.await();
                        return runtime.consume(record.confirmationId());
                    }),
                    executor.submit(() -> {
                        start.await();
                        return runtime.consume(record.confirmationId());
                    }));
            start.countDown();
            for (Future<Boolean> future : futures) {
                if (future.get()) {
                    successes.incrementAndGet();
                }
            }
        } finally {
            executor.shutdownNow();
        }
        assertThat(successes.get()).isEqualTo(1);
    }

    @Test
    void concurrentIdempotencyClaimAllowsExactlyOneWriter() throws Exception {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "concurrent-idem.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        ClockProvider clock = SkillRuntimeTestSupport.clock();
        IdempotencyRuntime runtime = new IdempotencyRuntime(
                new SkillIdempotencyRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock,
                SkillRuntimeTestSupport.mapper(), SkillRuntimeTestSupport.properties());
        String key = runtime.key(1L, "SKILL", "WRITE_ACTION", Map.of("a", 1));

        AtomicInteger claimed = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures = List.of(
                    executor.submit(() -> {
                        start.await();
                        return runtime.claim(1L, "SKILL", "WRITE_ACTION", key, Map.of("a", 1));
                    }),
                    executor.submit(() -> {
                        start.await();
                        return runtime.claim(1L, "SKILL", "WRITE_ACTION", key, Map.of("a", 1));
                    }));
            start.countDown();
            for (Future<Boolean> future : futures) {
                if (future.get()) {
                    claimed.incrementAndGet();
                }
            }
        } finally {
            executor.shutdownNow();
        }
        assertThat(claimed.get()).isEqualTo(1);
        Long rows = SkillRuntimeTestSupport.jdbc(dataSource).queryForObject(
                "SELECT count(*) FROM skill_idempotency_record WHERE idempotency_key = :key",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("key", key), Long.class);
        assertThat(rows).isEqualTo(1);
    }
}
