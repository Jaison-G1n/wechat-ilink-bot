package com.example.ilinkbot.service.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class FollowUpConversationServiceTests {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-22T03:00:00Z"), ZoneOffset.UTC);

    @Test
    void oneOptionCanBeConfirmedOnlyOnceAndReceivesPayload() {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        AtomicInteger executions = new AtomicInteger();
        VideoPayload payload = new VideoPayload("answer", "2026-07-22/generated-audio/id.mp3");

        String proposal = service.register(
                "user-1", FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION, payload, Duration.ofMinutes(10),
                "语音已经生成。",
                List.of(new FollowUpConversationService.Option<>(
                        "GENERATE_SUBTITLE_VIDEO", "生成带字幕的视频",
                        (userId, value) -> userId + ":" + value.audioPath() + ":" + executions.incrementAndGet()
                ))
        );

        assertThat(proposal).isEqualTo("语音已经生成。\n\n要我帮你生成带字幕的视频吗？");
        assertThat(service.handle("user-1", "需要")).contains("user-1:2026-07-22/generated-audio/id.mp3:1");
        assertThat(service.handle("user-1", "需要").orElseThrow()).contains("已经处理过");
        assertThat(executions).hasValue(1);
    }

    @Test
    void singleCharacterWantReplyConfirmsSubtitleVideo() {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        AtomicInteger executions = new AtomicInteger();
        service.register(
                "user-1",
                FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION,
                "payload",
                Duration.ofMinutes(10),
                "语音已经生成。",
                List.of(new FollowUpConversationService.Option<>(
                        "GENERATE_SUBTITLE_VIDEO",
                        "生成带字幕的视频",
                        java.util.Set.of("要", "做吧"),
                        (userId, payload) -> String.valueOf(executions.incrementAndGet())
                ))
        );

        assertThat(service.handle("user-1", "要")).contains("1");
        assertThat(executions).hasValue(1);
    }

    @Test
    void contextSpecificReplyDoesNotConfirmAnUnrelatedProposal() {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        AtomicInteger executions = new AtomicInteger();
        service.register(
                "user-1",
                "UNRELATED_CONFIRMATION",
                "payload",
                Duration.ofMinutes(10),
                "是否继续？",
                List.of(option(executions))
        );

        assertThat(service.handle("user-1", "要")).isEmpty();
        assertThat(executions).hasValue(0);
    }

    @Test
    void confirmationIsConsumedAtomicallyUnderConcurrency() throws Exception {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        AtomicInteger executions = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        service.register(
                "user-1", FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION, "payload", Duration.ofMinutes(10),
                "语音已经生成。",
                List.of(new FollowUpConversationService.Option<>(
                        "GENERATE_SUBTITLE_VIDEO", "生成带字幕的视频",
                        (userId, value) -> String.valueOf(executions.incrementAndGet())
                ))
        );

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { start.await(); return service.handle("user-1", "生成视频"); });
            var second = executor.submit(() -> { start.await(); return service.handle("user-1", "生成视频"); });
            start.countDown();
            assertThat(first.get(2, TimeUnit.SECONDS)).isPresent();
            assertThat(second.get(2, TimeUnit.SECONDS)).isPresent();
        }
        assertThat(executions).hasValue(1);
    }

    @Test
    void videoCancellationAndExpirationReturnExplicitReplies() {
        FollowUpConversationService cancelled = service(Duration.ofMinutes(10));
        AtomicInteger cancelledExecutions = new AtomicInteger();
        cancelled.register(
                "user-1", FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION, "payload", Duration.ofMinutes(10),
                "语音已经生成。", List.of(option(cancelledExecutions))
        );
        assertThat(cancelled.handle("user-1", "不需要").orElseThrow()).contains("已取消，不会生成字幕视频");
        assertThat(cancelled.handle("user-1", "需要").orElseThrow()).contains("已取消");
        assertThat(cancelledExecutions).hasValue(0);

        FollowUpConversationService expired = service(Duration.ofMinutes(10));
        AtomicInteger expiredExecutions = new AtomicInteger();
        expired.register(
                "user-2", FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION, "payload", Duration.ZERO,
                "语音已经生成。", List.of(option(expiredExecutions))
        );
        assertThat(expired.handle("user-2", "需要"))
                .contains(FollowUpConversationService.EXPIRED_VIDEO_REPLY);
        assertThat(expiredExecutions).hasValue(0);
    }

    @Test
    void longSentenceDoesNotMatchShortConfirmationAndClearsContext() {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        AtomicInteger executions = new AtomicInteger();
        service.register(
                "user-1", FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION, "payload", Duration.ofMinutes(10),
                "语音已经生成。", List.of(option(executions))
        );

        assertThat(service.handle("user-1", "这是我需要的东西")).isEmpty();
        assertThat(service.handle("user-1", "需要")).isEmpty();
        assertThat(executions).hasValue(0);
    }

    @Test
    void twoOptionsRequireExplicitSelectionAndFailuresAreSafe() {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        String proposal = service.register(
                "user-1", "IMAGE_DISCOVERY", "image", Duration.ofMinutes(10), "一张图片。",
                List.of(
                        new FollowUpConversationService.Option<>("FIRST", "提取文字", (userId, value) -> "first"),
                        new FollowUpConversationService.Option<>("SECOND", "详细描述", (userId, value) -> "second")
                )
        );
        assertThat(proposal).contains("1. 提取文字", "2. 详细描述");
        assertThat(service.handle("user-1", "可以").orElseThrow()).contains("请回复 1 或 2");
        assertThat(service.handle("user-1", "2")).contains("second");

        FollowUpConversationService failed = service(Duration.ofMinutes(10));
        failed.register(
                "user-2", "IMAGE_DISCOVERY", "image", Duration.ofMinutes(10), "一张图片。",
                List.of(new FollowUpConversationService.Option<>("FAIL", "继续", (userId, value) -> {
                    throw new IllegalStateException("boom");
                }))
        );
        assertThat(failed.handle("user-2", "是").orElseThrow()).contains("没有执行成功");
    }

    @Test
    void invalidProposalIsRejected() {
        FollowUpConversationService service = service(Duration.ofMinutes(10));
        assertThatThrownBy(() -> service.register(
                "user-1", "", "payload", Duration.ofMinutes(10), "summary", List.of(option(new AtomicInteger()))
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private FollowUpConversationService service(Duration ttl) {
        return new FollowUpConversationService(ttl, CLOCK);
    }

    private FollowUpConversationService.Option<String> option(AtomicInteger executions) {
        return new FollowUpConversationService.Option<>(
                "GENERATE_SUBTITLE_VIDEO", "生成带字幕的视频",
                (userId, payload) -> String.valueOf(executions.incrementAndGet())
        );
    }

    private record VideoPayload(String answer, String audioPath) { }
}
