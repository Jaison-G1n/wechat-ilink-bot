package com.example.ilinkbot.db.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.model.EphemeralContext;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class EphemeralContextRepositoryTests {

    @TempDir
    Path tempDir;

    private EphemeralContextRepository repository;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "ephemeral.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        NamedParameterJdbcTemplate jdbc = SkillRuntimeTestSupport.jdbc(dataSource);
        repository = new EphemeralContextRepository(jdbc);
    }

    @Test
    void upsertOverwritesSameUserAndType() {
        Instant t0 = Instant.parse("2026-08-05T00:00:00Z");
        EphemeralContext first = repository.upsert(context("u1", "TEST", t0, t0.plus(10, ChronoUnit.MINUTES)));
        EphemeralContext second = repository.upsert(
                context("u1", "TEST", t0.plusSeconds(1), t0.plus(20, ChronoUnit.MINUTES)));

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(repository.findByUserAndType("u1", "TEST")).hasValueSatisfying(row ->
                assertThat(row.expiresAt()).isEqualTo(t0.plus(20, ChronoUnit.MINUTES)));
    }

    @Test
    void claimPendingSucceedsOnlyOnceAndOnlyWhenLive() {
        Instant t0 = Instant.parse("2026-08-05T00:00:00Z");
        EphemeralContext row = repository.upsert(context("u1", "TEST", t0, t0.plus(10, ChronoUnit.MINUTES)));
        Instant claimAt = t0.plusSeconds(5);

        assertThat(repository.claimPending(row.id(), "u1", "CONSUMED", 0,
                claimAt, claimAt.plus(1, ChronoUnit.MINUTES))).isTrue();
        assertThat(repository.claimPending(row.id(), "u1", "CONSUMED", 0,
                claimAt.plusSeconds(1), claimAt.plus(1, ChronoUnit.MINUTES))).isFalse();
    }

    @Test
    void expiredRowCannotBeClaimedButCanBeMarkedExpired() {
        Instant t0 = Instant.parse("2026-08-05T00:00:00Z");
        EphemeralContext row = repository.upsert(context("u1", "TEST", t0, t0.plus(10, ChronoUnit.MINUTES)));
        Instant later = t0.plus(11, ChronoUnit.MINUTES);

        assertThat(repository.claimPending(row.id(), "u1", "CONSUMED", 0,
                later, later.plus(1, ChronoUnit.MINUTES))).isFalse();
        assertThat(repository.claimExpired(row.id(), "u1", later, later.plus(1, ChronoUnit.MINUTES))).isTrue();
        assertThat(repository.findByUserAndType("u1", "TEST")).hasValueSatisfying(row2 ->
                assertThat(row2.status()).isEqualTo("EXPIRED"));
    }

    @Test
    void deleteAndDeleteExpired() {
        Instant t0 = Instant.parse("2026-08-05T00:00:00Z");
        repository.upsert(context("u1", "TEST", t0, t0.plus(10, ChronoUnit.MINUTES)));
        repository.upsert(context("u2", "TEST", t0.minusSeconds(5), t0.minusSeconds(1)));

        assertThat(repository.deleteExpired(t0)).isEqualTo(1);
        repository.delete("u1", "TEST");
        assertThat(repository.findByUserAndType("u1", "TEST")).isEmpty();
    }

    private EphemeralContext context(String userKey, String type, Instant createdAt, Instant expiresAt) {
        return new EphemeralContext(0, userKey, type, "key", "{}", "", "[]",
                "PENDING", -1, createdAt, expiresAt, createdAt);
    }
}
