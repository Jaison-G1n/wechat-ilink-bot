package com.example.ilinkbot.skill.runtime.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord;
import com.example.ilinkbot.db.repository.skill.SkillExecutionAuditRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Instant;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class AuditRuntimeTests {

    @TempDir
    Path tempDir;

    @Test
    void recordsSuccessAndFailureWithoutBreaking() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "audit.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        NamedParameterJdbcTemplate jdbc = SkillRuntimeTestSupport.jdbc(dataSource);
        AuditRuntime runtime = new AuditRuntime(new SkillExecutionAuditRepository(jdbc));

        runtime.record(new SkillExecutionAuditRecord(0, "trc-1", "req-1", 1L, "conv1", "hello",
                "SKILL", "decision", "SUCCEEDED", "[]", "SKILL_A", 1, "ACTION", "WRITE",
                "{}", "[]", "ACTIVE", "preview", false, null, "[]", "key-1",
                "SUCCEEDED", null, null, Instant.now(), Instant.now(),
                SkillExecutionAuditRecord.RoutingMetrics.empty()));
        runtime.record(new SkillExecutionAuditRecord(0, "trc-2", "req-2", 1L, "conv1", "hello",
                "SKILL", "decision", "FAILED", "[]", "SKILL_A", 1, "ACTION", "WRITE",
                "{}", "[]", "ACTIVE", "preview", false, "CONFIRMED_EXECUTED", "[]", "key-2",
                "FAILED", "ERR", "message", Instant.now(), Instant.now(),
                SkillExecutionAuditRecord.RoutingMetrics.empty()));

        Long count = jdbc.queryForObject("SELECT count(*) FROM skill_execution_audit WHERE trace_id IN ('trc-1','trc-2')",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource(), Long.class);
        assertThat(count).isEqualTo(2);
    }

    @Test
    void maskRemovesSensitiveValues() {
        String masked = AuditRuntime.mask("{\"apiKey\":\"secret123\",\"password\":\"pwd\",\"weightKg\":70}");
        assertThat(masked).contains("\"apiKey\":\"***\"");
        assertThat(masked).contains("\"password\":\"***\"");
        assertThat(masked).doesNotContain("secret123");
        assertThat(masked).contains("weightKg");
    }
}
