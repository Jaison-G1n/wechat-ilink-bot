package com.example.ilinkbot.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.db.repository.EphemeralContextRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FollowUpConversationServiceTests {

    @TempDir
    Path tempDir;

    private EphemeralContextStore store;
    private MutableClock clock;
    private FollowUpActionHandler handler;
    private FollowUpConversationService service;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "followup.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        var mapper = SkillRuntimeTestSupport.mapper();
        store = new EphemeralContextStore(
                new EphemeralContextRepository(SkillRuntimeTestSupport.jdbc(dataSource)), mapper);
        clock = new MutableClock();
        handler = mock(FollowUpActionHandler.class);
        when(handler.followUpType()).thenReturn("TEST_TYPE");
        when(handler.execute(anyString(), anyString(), anyString())).thenReturn("执行完成");
        service = new FollowUpConversationService(
                store, mapper, List.of(handler), Duration.ofMinutes(10), clock);
    }

    @Test
    void registerThenHandleExecutesViaHandlerAndConsumesOnce() {
        registerSingleOption("u1");

        assertThat(service.handle("u1", "做").orElse("")).contains("执行完成");
        verify(handler).execute("u1", "ACTION_1", "payload");

        assertThat(service.handle("u1", "做").orElse("")).contains("已经处理过了");
    }

    @Test
    void negativeReplyCancelsAndKeepsCancelTombstone() {
        registerSingleOption("u1");

        assertThat(service.handle("u1", "不").orElse("")).contains("没问题");
        assertThat(service.handle("u1", "不").orElse("")).contains("没问题");
    }

    @Test
    void expiredProposalReturnsExpiredReply() {
        registerSingleOption("u1");

        clock.advance(Duration.ofMinutes(11));

        assertThat(service.handle("u1", "是").orElse("")).contains("已经过期");
        assertThat(service.handle("u1", "是").orElse("")).contains("已经过期");
    }

    @Test
    void twoInstancesSharingStoreOnlyOneConsumes() {
        registerSingleOption("u1");
        FollowUpConversationService second = new FollowUpConversationService(
                store, SkillRuntimeTestSupport.mapper(), List.of(handler),
                Duration.ofMinutes(10), clock);

        assertThat(service.handle("u1", "做").orElse("")).contains("执行完成");
        assertThat(second.handle("u1", "做").orElse("")).contains("已经处理过了");
    }

    @Test
    void unrelatedReplyKeepsProposalAndTwoOptionAffirmativeAsksWhich() {
        registerTwoOptions("u1");

        assertThat(service.handle("u1", "3")).isEmpty();
        assertThat(service.handle("u1", "是").orElse("")).contains("不确定你想选哪一个");
        assertThat(service.handle("u1", "1").orElse("")).contains("执行完成");
        verify(handler).execute("u1", "ACTION_1", "payload");
    }

    private void registerSingleOption(String userId) {
        service.register(userId, "TEST_TYPE", "payload", Duration.ofMinutes(10), "测试提议",
                List.of(new FollowUpConversationService.Option<>(
                        "ACTION_1", "执行动作", Set.of("做"), (u, p) -> "unused")));
    }

    private void registerTwoOptions(String userId) {
        service.register(userId, "TEST_TYPE", "payload", Duration.ofMinutes(10), "测试提议",
                List.of(
                        new FollowUpConversationService.Option<>(
                                "ACTION_1", "动作一", Set.of("做"), (u, p) -> "unused"),
                        new FollowUpConversationService.Option<>(
                                "ACTION_2", "动作二", Set.of("换"), (u, p) -> "unused")));
    }

    private static final class MutableClock extends Clock {

        private final AtomicLong millis = new AtomicLong(System.currentTimeMillis());

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }

        void advance(Duration duration) {
            millis.addAndGet(duration.toMillis());
        }
    }
}
