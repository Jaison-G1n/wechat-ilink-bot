package com.example.ilinkbot.context;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.repository.skill.ConversationSummaryRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConversationSummaryTests {

    @TempDir
    Path tempDir;

    private ConversationSummaryService service;
    private ConversationSummaryRepository repository;
    private ClockProvider clock;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "summary.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        repository = new ConversationSummaryRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper());
        service = new ConversationSummaryService(repository, clock);
    }

    @Test
    void upsertIncrementsVersionAndKeepsSingleRowPerUserConversation() {
        ConversationRuntimeContext runtime = new ConversationRuntimeContext(
                0, "conv1", 1L, "session-1", List.of(), null, null, null, 0, 1, clock.now());
        ConversationSummary first = service.update(runtime, "DINNER", "晚餐", List.of("预算100"),
                List.of(), List.of());
        ConversationSummary second = service.update(runtime, "DINNER", "晚餐", List.of("预算100"),
                List.of("两荤一素"), List.of());
        assertThat(second.version()).isEqualTo(first.version() + 1);
        assertThat(second.decisions()).contains("两荤一素");
    }

    @Test
    void summaryIsIsolatedByUserAndConversation() {
        ConversationRuntimeContext user1 = new ConversationRuntimeContext(
                0, "conv1", 1L, "session-1", List.of(), null, null, null, 0, 1, clock.now());
        service.update(user1, "DINNER", "晚餐", List.of(), List.of(), List.of());

        Optional<ConversationSummary> otherUser = service.find(2L, "conv1");
        assertThat(otherUser).isEmpty();
        Optional<ConversationSummary> otherConversation = service.find(1L, "conv2");
        assertThat(otherConversation).isEmpty();
        assertThat(service.find(1L, "conv1")).isPresent();
    }

    @Test
    void uniqueConstraintAllowsDifferentUsersOnSameConversationKey() {
        ConversationRuntimeContext user1 = new ConversationRuntimeContext(
                0, "conv1", 1L, null, List.of(), null, null, null, 0, 1, clock.now());
        ConversationRuntimeContext user2 = new ConversationRuntimeContext(
                0, "conv1", 2L, null, List.of(), null, null, null, 0, 1, clock.now());
        service.update(user1, "T1", "goal", List.of(), List.of(), List.of());
        service.update(user2, "T2", "goal", List.of(), List.of(), List.of());
        assertThat(service.find(1L, "conv1")).isPresent();
        assertThat(service.find(2L, "conv1")).isPresent();
    }
}
