package com.example.ilinkbot.skill.runtime.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.repository.skill.SkillSessionRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillSessionStoreTests {

    @TempDir
    Path tempDir;

    private SkillSessionStore store;
    private ClockProvider clock;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "sessions.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        store = new SkillSessionStoreImpl(new SkillSessionRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper()), clock);
    }

    @Test
    void createFindUpdateRoundTrip() {
        SkillSession created = store.create(session("s1", 1L, "conv1", SkillSessionState.ACTIVE, Map.of("a", 1)));
        Optional<SkillSession> found = store.findById("s1", 1L);
        assertThat(found).isPresent();
        assertThat(found.get().collectedParameters().get("a")).isEqualTo(1);

        SkillSession updated = store.update(found.get().withState(SkillSessionState.PAUSED, Instant.now()));
        assertThat(updated.currentState()).isEqualTo(SkillSessionState.PAUSED);
        assertThat(updated.version()).isEqualTo(created.version() + 1);
        assertThat(store.findById("s1", 1L).get().currentState()).isEqualTo(SkillSessionState.PAUSED);
    }

    @Test
    void optimisticLockRejectsStaleUpdate() {
        store.create(session("s1", 1L, "conv1", SkillSessionState.ACTIVE, Map.of()));
        SkillSession stale = store.findById("s1", 1L).orElseThrow();
        store.update(stale.withState(SkillSessionState.PAUSED, Instant.now()));
        assertThatThrownBy(() -> store.update(stale.withState(SkillSessionState.CANCELLED, Instant.now())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void userIdIsolationPreventsCrossUserRead() {
        store.create(session("s1", 1L, "conv1", SkillSessionState.ACTIVE, Map.of()));
        assertThat(store.findById("s1", 2L)).isEmpty();
        assertThat(store.findActiveByConversation("conv1", 2L)).isEmpty();
    }

    @Test
    void expiredSessionIsNotReturnedAsActive() {
        Instant now = Instant.now();
        clock.setClockForTest(java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        store.create(session("s1", 1L, "conv1", SkillSessionState.ACTIVE, Map.of())
                .withState(SkillSessionState.ACTIVE, now));
        clock.setClockForTest(java.time.Clock.fixed(now.plus(2, ChronoUnit.HOURS), java.time.ZoneOffset.UTC));
        assertThat(store.findActiveByConversation("conv1", 1L)).isEmpty();
    }

    private SkillSession session(String id, long userId, String conversationId, SkillSessionState state,
            Map<String, Object> parameters) {
        Instant now = clock.now();
        return new SkillSession(id, userId, conversationId, "TEST_SKILL", 1, "DO_READ", state,
                parameters, List.of(), List.of(), null, "topic", Map.of(), List.of(), null, null, 1,
                now.plus(1, ChronoUnit.HOURS), now, now, 0);
    }
}
