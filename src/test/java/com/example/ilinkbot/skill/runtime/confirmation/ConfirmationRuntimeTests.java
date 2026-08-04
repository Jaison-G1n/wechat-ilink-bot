package com.example.ilinkbot.skill.runtime.confirmation;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.repository.skill.SkillConfirmationRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfirmationRuntimeTests {

    @TempDir
    Path tempDir;

    private ConfirmationRuntime runtime;
    private ClockProvider clock;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "confirmation.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        runtime = new ConfirmationRuntime(
                new SkillConfirmationRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock);
    }

    @Test
    void confirmationIsSingleUse() {
        var record = runtime.create("session-1", 1L, "SKILL", "WRITE_ACTION", "hash", 1, 1, Duration.ofMinutes(10));
        assertThat(record.status()).isEqualTo(ConfirmationStatus.PENDING);
        assertThat(runtime.pendingForSession("session-1")).isPresent();
        assertThat(runtime.consume(record.confirmationId())).isTrue();
        assertThat(runtime.consume(record.confirmationId())).isFalse();
        assertThat(runtime.pendingForSession("session-1")).isEmpty();
    }

    @Test
    void expiredConfirmationCannotBeConsumed() {
        Instant now = Instant.now();
        clock.setClockForTest(java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        var record = runtime.create("session-1", 1L, "SKILL", "WRITE_ACTION", "hash", 1, 1,
                Duration.ofMinutes(10));
        clock.setClockForTest(java.time.Clock.fixed(now.plus(11, ChronoUnit.MINUTES), java.time.ZoneOffset.UTC));
        assertThat(runtime.consume(record.confirmationId())).isFalse();
    }

    @Test
    void onlyStoresTokenHashNotTheToken() {
        var record = runtime.create("session-1", 1L, "SKILL", "WRITE_ACTION", "hash", 1, 1, Duration.ofMinutes(10));
        assertThat(record.tokenHash()).hasSize(64);
        assertThat(record.tokenHash()).isNotEqualTo(record.confirmationId());
    }
}
