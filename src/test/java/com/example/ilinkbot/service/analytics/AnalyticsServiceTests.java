package com.example.ilinkbot.service.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.ilinkbot.db.model.analytics.*;
import com.example.ilinkbot.db.repository.analytics.*;
import com.example.ilinkbot.model.analytics.dto.PerformanceMetrics;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.util.ReflectionTestUtils;

class AnalyticsServiceTests {

    private static final String USER_A = "user-a";
    private static final long UID_A = 1L;
    private static final String USER_B = "user-b";
    private static final long UID_B = 2L;
    private static final long POST_ID = 100L;
    private static final long DRAFT_ID = 42L;
    private static final OffsetDateTime NOW = OffsetDateTime.now();

    private final BotUserResolver userResolver = mock();
    private final SocialPostRepository socialPostRepository = mock();
    private final MetricsSnapshotRepository metricsSnapshotRepository = mock();
    private final CommentFeedbackRepository commentFeedbackRepository = mock();
    private final ContentPerformanceReviewRepository contentPerformanceReviewRepository = mock();
    private final ContentStrategyRepository contentStrategyRepository = mock();
    private final StrategyChangeLogRepository strategyChangeLogRepository = mock();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private AnalyticsService service;

    @BeforeEach
    void setUp() {
        when(userResolver.requireDatabaseUserId(USER_A)).thenReturn(UID_A);
        when(userResolver.requireDatabaseUserId(USER_B)).thenReturn(UID_B);
        service = new AnalyticsService(userResolver, socialPostRepository, metricsSnapshotRepository,
                commentFeedbackRepository, contentPerformanceReviewRepository,
                contentStrategyRepository, strategyChangeLogRepository, objectMapper);
        ReflectionTestUtils.setField(service, "hmacSecret", "test-hmac-key");
    }

    // --- 1. updateStrategy 归属校验 ---

    @Test
    void updateStrategy_rejectsNotOwned() {
        when(socialPostRepository.findByUserId(UID_B)).thenReturn(List.of(
                new SocialPostRecord(1L, UID_B, 1L, "u", "X", NOW, NOW, NOW),
                new SocialPostRecord(2L, UID_B, 2L, "u", "X", NOW, NOW, NOW),
                new SocialPostRecord(3L, UID_B, 3L, "u", "X", NOW, NOW, NOW)));
        var strategy = new ContentStrategyRecord(1L, UID_A, "2026-07-27", "{}", "ACTIVE", "k", NOW, NOW);
        when(contentStrategyRepository.findById(1L)).thenReturn(Optional.of(strategy));
        assertThatThrownBy(() -> service.updateStrategy(USER_B, 1L, "{\"weights\":{\"diet\":30}}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("STRATEGY_NOT_OWNED");
    }

    // --- 2. approveStrategy 归属校验 ---

    @Test
    void approveStrategy_rejectsNotOwned() {
        var strategy = new ContentStrategyRecord(1L, UID_A, "2026-07-27", "{}", "DRAFT", "k", NOW, NOW);
        when(contentStrategyRepository.findById(1L)).thenReturn(Optional.of(strategy));
        assertThatThrownBy(() -> service.approveStrategy(USER_B, 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("STRATEGY_NOT_OWNED");
    }

    // --- 3. 同帖子同评论去重 ---

    @Test
    void saveComment_samePostDuplicateIgnored() {
        var post = new SocialPostRecord(POST_ID, UID_A, DRAFT_ID, "url", "X", NOW, NOW, NOW);
        when(socialPostRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(commentFeedbackRepository.findByPostIdAndContentHash(eq(POST_ID), anyString()))
                .thenReturn(Optional.of(new CommentFeedbackRecord(1L, UID_A, POST_ID, "anon", "dup", "hash", "NEUTRAL", "[]", NOW)));

        var result = service.saveComment(USER_A, POST_ID, "dup", "anon");
        assertThat(result.id()).isEqualTo(1L);
        verify(commentFeedbackRepository, never()).insert(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    // --- 4. 不同帖子相同评论可保存 ---

    @Test
    void saveComment_allowsSameContentDifferentPost() {
        var post1 = new SocialPostRecord(1L, UID_A, DRAFT_ID, "u", "X", NOW, NOW, NOW);
        var post2 = new SocialPostRecord(2L, UID_A, DRAFT_ID, "u", "X", NOW, NOW, NOW);
        when(socialPostRepository.findById(1L)).thenReturn(Optional.of(post1));
        when(socialPostRepository.findById(2L)).thenReturn(Optional.of(post2));
        when(commentFeedbackRepository.findByPostIdAndContentHash(eq(1L), anyString())).thenReturn(Optional.empty());
        when(commentFeedbackRepository.findByPostIdAndContentHash(eq(2L), anyString())).thenReturn(Optional.empty());
        when(commentFeedbackRepository.insert(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(inv -> new CommentFeedbackRecord(1L, inv.getArgument(0), inv.getArgument(1),
                        inv.getArgument(2), inv.getArgument(3), inv.getArgument(4), inv.getArgument(5), inv.getArgument(6), NOW));

        var c1 = service.saveComment(USER_A, 1L, "hello", "u1");
        var c2 = service.saveComment(USER_A, 2L, "hello", "u1");
        assertThat(c1.postId()).isEqualTo(1L);
        assertThat(c2.postId()).isEqualTo(2L);
    }

    // --- 5. 重复登记帖子返回已有 ---

    @Test
    void registerPublishedPost_idempotent() {
        var existing = new SocialPostRecord(POST_ID, UID_A, DRAFT_ID, "http://same", "X", NOW, NOW, NOW);
        when(socialPostRepository.findByDraftId(DRAFT_ID)).thenReturn(List.of(existing));

        var result = service.registerPublishedPost(USER_A, DRAFT_ID, "http://same", "2026-07-30T10:00:00");
        assertThat(result.id()).isEqualTo(POST_ID);
        verify(socialPostRepository, never()).insert(anyLong(), anyLong(), anyString(), anyString(), anyString());
    }

    // --- 6. HMAC 稳定 ---

    @Test
    void hmacStable() {
        String first = service.hmacSha256("user_abc");
        String second = service.hmacSha256("user_abc");
        String different = service.hmacSha256("user_def");
        assertThat(first).isEqualTo(second);
        assertThat(first).isNotEqualTo(different);
        assertThat(first).hasSize(64);
    }
}
