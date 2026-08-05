package com.example.ilinkbot.context;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.repository.EphemeralContextRepository;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EphemeralContextStoreTests {

    @TempDir
    Path tempDir;

    private EphemeralContextStore store;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "store.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        store = new EphemeralContextStore(
                new EphemeralContextRepository(SkillRuntimeTestSupport.jdbc(dataSource)),
                SkillRuntimeTestSupport.mapper());
    }

    @Test
    void healthPlanningPayloadRoundTrips() {
        Instant now = Instant.parse("2026-08-05T00:00:00Z");
        HealthPlanningRequest request = new HealthPlanningRequest(
                2, 30, 100.0, List.of("哑铃"), "家里", "MODERATE", "不吃辣",
                500.0, List.of(), List.of(), false, false, "安排");
        store.save("u1", "HEALTH_PLANNING", "", new StoredHealth(request, false),
                null, null, Duration.ofMinutes(10), now);

        var row = store.find("u1", "HEALTH_PLANNING").orElseThrow();
        StoredHealth loaded = store.readPayload(row, StoredHealth.class);
        assertThat(loaded.complete()).isFalse();
        assertThat(loaded.request().peopleCount()).isEqualTo(2);
        assertThat(loaded.request().dietaryRestrictions()).isEqualTo("不吃辣");
    }

    private record StoredHealth(HealthPlanningRequest request, boolean complete) {
    }
}
