package com.example.ilinkbot.skill.runtime.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.repository.skill.SkillIdempotencyRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IdempotencyRuntimeTests {

    @TempDir
    Path tempDir;

    private IdempotencyRuntime runtime;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "idempotency.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        ClockProvider clock = SkillRuntimeTestSupport.clock();
        runtime = new IdempotencyRuntime(
                new SkillIdempotencyRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock,
                SkillRuntimeTestSupport.mapper(), SkillRuntimeTestSupport.properties());
    }

    @Test
    void duplicateKeyCannotBeClaimedTwice() {
        String key = runtime.key(1L, "SKILL", "WRITE_ACTION", Map.of("a", 1));
        assertThat(runtime.claim(1L, "SKILL", "WRITE_ACTION", key, Map.of("a", 1))).isTrue();
        assertThat(runtime.claim(1L, "SKILL", "WRITE_ACTION", key, Map.of("a", 1))).isFalse();
        assertThat(runtime.existingResult(key)).isEmpty();

        runtime.complete(key, "OK:{}");
        assertThat(runtime.existingResult(key)).contains("OK:{}");
    }

    @Test
    void failedClaimCanBeDeletedForRetry() {
        String key = runtime.key(1L, "SKILL", "WRITE_ACTION", Map.of("a", 1));
        assertThat(runtime.claim(1L, "SKILL", "WRITE_ACTION", key, Map.of("a", 1))).isTrue();
        runtime.delete(key);
        assertThat(runtime.claim(1L, "SKILL", "WRITE_ACTION", key, Map.of("a", 1))).isTrue();
    }

    @Test
    void keyStableForSameParametersAndUser() {
        String first = runtime.key(1L, "SKILL", "WRITE_ACTION", Map.of("a", 1, "b", "x"));
        String second = runtime.key(1L, "SKILL", "WRITE_ACTION", Map.of("b", "x", "a", 1));
        assertThat(first).isEqualTo(second);
        assertThat(runtime.key(2L, "SKILL", "WRITE_ACTION", Map.of("a", 1))).isNotEqualTo(first);
    }
}
