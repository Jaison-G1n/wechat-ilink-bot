package com.example.ilinkbot.routing.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord;
import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord.RoutingMetrics;
import com.example.ilinkbot.db.repository.skill.SkillExecutionAuditRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.example.ilinkbot.skill.runtime.audit.AuditRuntime;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RoutingAnalyticsTests {

    @TempDir
    Path tempDir;

    private RoutingAnalyticsService analytics;
    private SkillExecutionAuditRepository auditRepository;
    private ClockProvider clock;
    private javax.sql.DataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "analytics.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        auditRepository = new SkillExecutionAuditRepository(SkillRuntimeTestSupport.jdbc(dataSource));
        analytics = new RoutingAnalyticsService(new RoutingAnalyticsRepository(
                SkillRuntimeTestSupport.jdbc(dataSource)));
    }

    @Test
    void snapshotAggregatesHitsLatenciesAndDistributions() {
        audit(1L, "trc-1", "EXPECTED_INPUT", 10, null, 0, "HANDLED", "FIELD_ANSWER");
        audit(1L, "trc-2", "RULE", 20, null, 0, "HANDLED", "NEW_TOPIC");
        audit(1L, "trc-3", "RULE", 30, null, 0, "HANDLED", "NEW_TOPIC");
        audit(1L, "trc-4", "INTENT_MODEL", 50, 25, 1, "CLARIFICATION", "AMBIGUOUS");
        audit(1L, "trc-5", "LEGACY", 15, null, 0, "HANDLED", "READ_ONLY_INTERRUPT");
        audit(2L, "trc-6", "RULE", 40, null, 0, "HANDLED", "NEW_TOPIC");

        RoutingMetricsSnapshot snapshot = analytics.snapshot(new RoutingMetricsQuery(1L, null, null));
        assertThat(snapshot.totalMessages()).isEqualTo(5);
        assertThat(snapshot.expectedInputHits()).isEqualTo(1);
        assertThat(snapshot.ruleHits()).isEqualTo(2);
        assertThat(snapshot.modelCalledCount()).isEqualTo(1);
        assertThat(snapshot.legacyFallbackCount()).isEqualTo(1);
        assertThat(snapshot.clarificationCount()).isEqualTo(1);
        assertThat(snapshot.avgModelCallsPerMessage()).isEqualTo(0.2);
        assertThat(snapshot.p50TotalLatencyMs()).isEqualTo(20);
        assertThat(snapshot.p95TotalLatencyMs()).isEqualTo(50);
        assertThat(snapshot.p50ModelLatencyMs()).isEqualTo(25);
        assertThat(snapshot.relationDistribution()).containsEntry("AMBIGUOUS", 1L);
        assertThat(snapshot.relationDistribution()).containsEntry("NEW_TOPIC", 2L);
    }

    @Test
    void failureSamplesCanBeListedForReplayConversion() {
        audit(1L, "trc-fail", "RULE", 10, null, 0, "FAILED", "NEW_TOPIC");
        audit(1L, "trc-ok", "RULE", 10, null, 0, "HANDLED", "NEW_TOPIC");
        List<RoutingFailureSample> samples = analytics.failures(new RoutingMetricsQuery(1L, null, null), 10);
        assertThat(samples).hasSize(1);
        assertThat(samples.get(0).traceId()).isEqualTo("trc-fail");
    }

    private void audit(long userId, String traceId, String finalRouteSource, long totalLatencyMs,
            Integer modelLatencyMs, int modelCalled, String responseStatus, String relation) {
        RoutingMetrics metrics = new RoutingMetrics("ROUTING",
                "EXPECTED_INPUT".equals(finalRouteSource),
                "RULE".equals(finalRouteSource),
                modelCalled == 1,
                modelLatencyMs == null ? null : "intent-model",
                modelLatencyMs,
                totalLatencyMs,
                null,
                null,
                "LEGACY".equals(finalRouteSource) ? "LEGACY" : "",
                "",
                "CLARIFICATION".equals(responseStatus),
                3,
                finalRouteSource,
                true,
                responseStatus);
        SkillExecutionAuditRecord record = new SkillExecutionAuditRecord(
                0, traceId, "req-" + traceId, userId, "conv1", "text",
                "ROUTING", "", relation, "[]", "", 0, "", "READ", "{}", "[]", "", "",
                false, null, "[]", "", "FAILED".equals(responseStatus) ? "ERR" : null,
                "FAILED".equals(responseStatus) ? "failed" : null,
                "",
                Instant.now(), Instant.now(), metrics);
        auditRepository.insert(record);
    }
}
