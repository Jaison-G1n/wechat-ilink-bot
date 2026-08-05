package com.example.ilinkbot.skill.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.ConversationRuntimeContext;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.repository.skill.SkillConfirmationRepository;
import com.example.ilinkbot.db.repository.skill.SkillExecutionAuditRepository;
import com.example.ilinkbot.db.repository.skill.SkillIdempotencyRepository;
import com.example.ilinkbot.db.repository.skill.SkillSessionRepository;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.RelationType;
import com.example.ilinkbot.routing.RouteDecision;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.audit.AuditRuntime;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationRuntime;
import com.example.ilinkbot.skill.runtime.idempotency.IdempotencyRuntime;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStore;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStoreImpl;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

class ResumeOptimizationTests {

    @TempDir
    Path tempDir;

    private SkillExecutionService service;
    private SkillSessionStore sessionStore;
    private IdempotencyRuntime idempotencyRuntime;
    private ClockProvider clock;
    private DataSource dataSource;
    private FakeGenerateSkill generateSkill;
    private SkillRuntimeProperties properties;

    @BeforeEach
    void setUp() {
        dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "resume.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        properties = SkillRuntimeTestSupport.properties();
        generateSkill = new FakeGenerateSkill();
        var registry = new SkillRegistry(List.of(generateSkill));
        sessionStore = new SkillSessionStoreImpl(new SkillSessionRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper()), clock);
        idempotencyRuntime = new IdempotencyRuntime(
                new SkillIdempotencyRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock,
                SkillRuntimeTestSupport.mapper(), properties);
        service = new SkillExecutionService(registry, sessionStore,
                new ConfirmationRuntime(new SkillConfirmationRepository(
                        SkillRuntimeTestSupport.jdbc(dataSource)), clock),
                idempotencyRuntime,
                new AuditRuntime(new SkillExecutionAuditRepository(
                        SkillRuntimeTestSupport.jdbc(dataSource))),
                clock, properties, SkillRuntimeTestSupport.mapper());
    }

    @Test
    void staleIdempotencyRecordCanBeReclaimed() {
        String key = idempotencyRuntime.key(1L, FakeGenerateSkill.CODE, "GENERATE", Map.of("a", 1));
        assertThat(idempotencyRuntime.claim(1L, FakeGenerateSkill.CODE, "GENERATE", key, Map.of("a", 1))).isTrue();
        assertThat(idempotencyRuntime.claim(1L, FakeGenerateSkill.CODE, "GENERATE", key, Map.of("a", 1))).isFalse();
        // 模拟进程中断留下的超时残留
        SkillRuntimeTestSupport.jdbc(dataSource).update(
                "UPDATE skill_idempotency_record SET created_at = :old WHERE idempotency_key = :key",
                new MapSqlParameterSource("key", key)
                        .addValue("old", clock.now().minus(30, ChronoUnit.MINUTES).toString()));
        assertThat(idempotencyRuntime.claim(1L, FakeGenerateSkill.CODE, "GENERATE", key, Map.of("a", 1))).isTrue();
    }

    @Test
    void generateResultIsReusedInsteadOfReinvokingModel() {
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "generate");
        ConversationRuntimeContext runtime = new ConversationRuntimeContext(
                0, "conv1", 1L, null, List.of(), null, null, null, 0, 1, clock.now());
        RouteDecision decision = RouteDecision.skill(RelationType.NEW_TOPIC, FakeGenerateSkill.CODE,
                "GENERATE", Map.of("topic", "周报"), 90, RiskLevel.GENERATE, "TEST");
        SkillSession session = service.newSession(context, decision);
        sessionStore.create(session);

        SkillResult<?> first = service.execute(context, runtime, session, decision);
        assertThat(first.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(generateSkill.invocations()).isEqualTo(1);

        SkillSession reloaded = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        SkillResult<?> second = service.execute(context, runtime, reloaded, decision);
        assertThat(second.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(second.userMessage()).contains("复用");
        assertThat(generateSkill.invocations()).isEqualTo(1);
        assertThat(reloaded.stepOutputs()).isNotEmpty();
    }

    @Test
    void stepOutputsSurviveReload() {
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "generate");
        ConversationRuntimeContext runtime = new ConversationRuntimeContext(
                0, "conv1", 1L, null, List.of(), null, null, null, 0, 1, clock.now());
        RouteDecision decision = RouteDecision.skill(RelationType.NEW_TOPIC, FakeGenerateSkill.CODE,
                "GENERATE", Map.of("topic", "周报"), 90, RiskLevel.GENERATE, "TEST");
        SkillSession session = service.newSession(context, decision);
        sessionStore.create(session);
        service.execute(context, runtime, session, decision);

        SkillSession reloaded = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        assertThat(reloaded.stepOutputs()).hasSize(1);
        assertThat(reloaded.stepOutputs().get(0).get("actionCode")).isEqualTo("GENERATE");
        assertThat(reloaded.stepOutputs().get(0).get("data")).isNotNull();
    }

    private static final class FakeGenerateSkill implements
            BusinessSkill<Map<String, Object>, Object>,
            SkillParameterCodec<Map<String, Object>>,
            SkillInputSchemaProvider {

        static final String CODE = "FAKE_GENERATE";
        private int invocations;

        @Override
        public String code() {
            return CODE;
        }

        @Override
        public int version() {
            return 1;
        }

        @Override
        public SkillMetadata metadata() {
            return new SkillMetadata(CODE, "fake generate", "fake",
                    Map.of("GENERATE", RiskLevel.GENERATE));
        }

        @Override
        public SkillResult<Object> handle(RequestContext context, SkillSession session,
                Map<String, Object> parameters) {
            invocations++;
            return SkillResult.success(CODE, 1, "GENERATE",
                    Map.of("result", "周报内容", "topic", parameters.get("topic")),
                    "已生成周报。", context.traceId());
        }

        @Override
        public Map<String, Object> fromParameters(Map<String, Object> parameters) {
            return parameters == null ? Map.of() : parameters;
        }

        @Override
        public List<ExpectedInputSchema> expectedInputs(String actionCode) {
            return List.of();
        }

        int invocations() {
            return invocations;
        }
    }
}
