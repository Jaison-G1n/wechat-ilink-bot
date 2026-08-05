package com.example.ilinkbot.skill.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.ConversationRuntimeContext;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.repository.skill.ConversationRuntimeContextRepository;
import com.example.ilinkbot.db.repository.skill.SkillConfirmationRepository;
import com.example.ilinkbot.db.repository.skill.SkillExecutionAuditRepository;
import com.example.ilinkbot.db.repository.skill.SkillIdempotencyRepository;
import com.example.ilinkbot.db.repository.skill.SkillSessionRepository;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.RelationType;
import com.example.ilinkbot.routing.RouteDecision;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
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
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillExecutionServiceConfirmationTests {

    @TempDir
    Path tempDir;

    private SkillExecutionService service;
    private SkillSessionStore sessionStore;
    private ClockProvider clock;
    private DataSource dataSource;
    private FakeWriteSkill skill;

    @BeforeEach
    void setUp() {
        dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "execution.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        SkillRuntimeProperties properties = SkillRuntimeTestSupport.properties();
        skill = new FakeWriteSkill();
        SkillRegistry registry = new SkillRegistry(List.of(skill));
        sessionStore = new SkillSessionStoreImpl(new SkillSessionRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper()), clock);
        ConfirmationRuntime confirmationRuntime = new ConfirmationRuntime(
                new SkillConfirmationRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock);
        IdempotencyRuntime idempotencyRuntime = new IdempotencyRuntime(
                new SkillIdempotencyRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock,
                SkillRuntimeTestSupport.mapper(), properties);
        AuditRuntime auditRuntime = new AuditRuntime(
                new SkillExecutionAuditRepository(SkillRuntimeTestSupport.jdbc(dataSource)));
        service = new SkillExecutionService(registry, sessionStore, confirmationRuntime, idempotencyRuntime,
                auditRuntime, clock, properties, SkillRuntimeTestSupport.mapper());
    }

    @Test
    void confirmationIsSingleUseAcrossDuplicateSubmits() {
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "do write");
        ConversationRuntimeContext runtime = runtime(1, null);
        SkillSession session = createSession(context, runtime);

        SkillResult<?> first = service.execute(context, runtime, session, decision());
        assertThat(first.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        assertThat(first.confirmation()).isNotNull();

        SkillSession withConfirmation = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        SkillResult<?> executed = service.confirmAndExecute(context, runtime, withConfirmation);
        assertThat(executed.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(skill.writeCount()).isEqualTo(1);

        SkillResult<?> duplicate = service.confirmAndExecute(
                context, runtime, sessionStore.findById(session.sessionId(), 1L).orElseThrow());
        assertThat(duplicate.status()).isEqualTo(SkillStatus.REJECTED);
        assertThat(skill.writeCount()).isEqualTo(1);
    }

    @Test
    void topicSwitchInvalidatesOldConfirmation() {
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "do write");
        ConversationRuntimeContext runtime = runtime(1, null);
        SkillSession session = createSession(context, runtime);
        service.execute(context, runtime, session, decision());

        SkillSession withConfirmation = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        ConversationRuntimeContext switched = runtime(2, null);
        SkillResult<?> executed = service.confirmAndExecute(context, switched, withConfirmation);
        assertThat(executed.status()).isEqualTo(SkillStatus.REJECTED);
        assertThat(executed.errorCode()).isEqualTo("TOPIC_SWITCHED");
        assertThat(skill.writeCount()).isZero();
    }

    @Test
    void dataVersionChangeInvalidatesOldConfirmation() {
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "do write");
        ConversationRuntimeContext runtime = runtime(1, null);
        SkillSession session = createSession(context, runtime);
        service.execute(context, runtime, session, decision());

        SkillRuntimeTestSupport.jdbc(dataSource).update(
                "UPDATE skill_session SET data_version = data_version + 1 WHERE session_id = :sessionId",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("sessionId", session.sessionId()));
        SkillSession stale = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        SkillResult<?> executed = service.confirmAndExecute(context, runtime, stale);
        assertThat(executed.status()).isEqualTo(SkillStatus.REJECTED);
        assertThat(executed.errorCode()).isEqualTo("DATA_VERSION_CHANGED");
        assertThat(skill.writeCount()).isZero();
    }

    @Test
    void crossUserCannotConfirm() {
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "do write");
        ConversationRuntimeContext runtime = runtime(1, null);
        SkillSession session = createSession(context, runtime);
        service.execute(context, runtime, session, decision());

        RequestContext otherUser = SkillRuntimeTestSupport.request("u2", 2L, "conv2", "do write");
        SkillSession withConfirmation = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        SkillResult<?> executed = service.confirmAndExecute(otherUser, runtime, withConfirmation);
        assertThat(executed.status()).isEqualTo(SkillStatus.REJECTED);
        assertThat(executed.errorCode()).isEqualTo("CONFIRMATION_USER_MISMATCH");
        assertThat(skill.writeCount()).isZero();
    }

    @Test
    void expiredConfirmationCannotExecute() {
        Instant now = Instant.now();
        clock.setClockForTest(java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        RequestContext context = SkillRuntimeTestSupport.request("u1", 1L, "conv1", "do write");
        ConversationRuntimeContext runtime = runtime(1, null);
        SkillSession session = createSession(context, runtime);
        service.execute(context, runtime, session, decision());

        clock.setClockForTest(java.time.Clock.fixed(now.plusSeconds(700), java.time.ZoneOffset.UTC));
        SkillSession withConfirmation = sessionStore.findById(session.sessionId(), 1L).orElseThrow();
        SkillResult<?> executed = service.confirmAndExecute(context, runtime, withConfirmation);
        assertThat(executed.status()).isEqualTo(SkillStatus.REJECTED);
        assertThat(skill.writeCount()).isZero();
    }

    private SkillSession createSession(RequestContext context, ConversationRuntimeContext runtime) {
        SkillSession session = service.newSession(context, decision());
        sessionStore.create(session);
        return session;
    }

    private ConversationRuntimeContext runtime(int topicVersion, String activeSessionId) {
        return new ConversationRuntimeContext(0, "conv1", 1L, activeSessionId, List.of(), null,
                null, null, 0, topicVersion, clock.now());
    }

    private RouteDecision decision() {
        return RouteDecision.skill(RelationType.NEW_TOPIC, FakeWriteSkill.CODE, "DO_WRITE",
                Map.of("k", "v"), 90, RiskLevel.WRITE, "TEST");
    }

    private static final class FakeWriteSkill implements
            ConfirmableBusinessSkill<Map<String, Object>, Map<String, Object>>,
            SkillParameterCodec<Map<String, Object>>,
            SkillInputSchemaProvider {

        static final String CODE = "FAKE_WRITE";
        private int writeCount;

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
            return new SkillMetadata(CODE, "fake", "fake", Map.of("DO_WRITE", RiskLevel.WRITE));
        }

        @Override
        public SkillResult<Map<String, Object>> handle(RequestContext context, SkillSession session,
                Map<String, Object> parameters) {
            return SkillResult.needsConfirmation(CODE, 1, "DO_WRITE",
                    new ActionPreview("DO_WRITE", "将执行写操作", Map.of(), Map.of("done", true)),
                    null, "请确认执行写操作", context.traceId());
        }

        @Override
        public SkillResult<Map<String, Object>> executeConfirmed(RequestContext context, SkillSession session,
                Map<String, Object> parameters) {
            writeCount++;
            return SkillResult.success(CODE, 1, "DO_WRITE", Map.of("done", true), "已执行写操作",
                    context.traceId());
        }

        @Override
        public Map<String, Object> fromParameters(Map<String, Object> parameters) {
            return parameters == null ? Map.of() : parameters;
        }

        @Override
        public List<ExpectedInputSchema> expectedInputs(String actionCode) {
            return List.of();
        }

        int writeCount() {
            return writeCount;
        }
    }
}
