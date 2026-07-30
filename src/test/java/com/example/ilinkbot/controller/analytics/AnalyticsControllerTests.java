package com.example.ilinkbot.controller.analytics;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.ilinkbot.db.model.analytics.*;
import com.example.ilinkbot.model.analytics.dto.*;
import com.example.ilinkbot.service.analytics.AnalyticsService;
import org.springframework.test.util.ReflectionTestUtils;

class AnalyticsControllerTests {

    private final AnalyticsService analyticsService = mock();
    private MockMvc mockMvc;
    private static final String USER = "1";
    private static final long POST_ID = 1L;
    private static final long STRATEGY_ID = 1L;
    private static final OffsetDateTime NOW = OffsetDateTime.now();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new AnalyticsController(analyticsService)).build();
        ReflectionTestUtils.setField(analyticsService, "hmacSecret", "test-hmac-key");
    }

    @Test
    void saveMetrics_success() throws Exception {
        var record = new MetricsSnapshotRecord(1L, 1L, POST_ID, 100, 10, 5, 3, 2, 1, NOW, "uk", NOW);
        when(analyticsService.saveMetricsSnapshot(USER, POST_ID, 100, 10, 5, 3, 2, 1)).thenReturn(record);

        mockMvc.perform(post("/api/social-posts/{id}/metrics", POST_ID)
                        .header("X-Bot-User-Id", USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"viewCount\":100,\"likeCount\":10,\"collectCount\":5,\"commentCount\":3,\"shareCount\":2,\"followerGrowth\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void saveMetrics_negativeRejected() throws Exception {
        mockMvc.perform(post("/api/social-posts/{id}/metrics", POST_ID)
                        .header("X-Bot-User-Id", USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"viewCount\":-1,\"likeCount\":0,\"collectCount\":0,\"commentCount\":0,\"shareCount\":0,\"followerGrowth\":0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void saveComment_success() throws Exception {
        var record = new CommentFeedbackRecord(1L, 1L, POST_ID, "anon", "nice", "hash", "POSITIVE", "[]", NOW);
        when(analyticsService.saveComment(USER, POST_ID, "nice food", "u1")).thenReturn(record);

        mockMvc.perform(post("/api/social-posts/{id}/comments", POST_ID)
                        .header("X-Bot-User-Id", USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"nice food\",\"commenterIdentity\":\"u1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void saveComment_emptyContentRejected() throws Exception {
        mockMvc.perform(post("/api/social-posts/{id}/comments", POST_ID)
                        .header("X-Bot-User-Id", USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"\",\"commenterIdentity\":\"u1\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void generateReview_success() throws Exception {
        var record = new ContentPerformanceReviewRecord(1L, POST_ID, 1L, "2026-07-30", "2026-07-30",
                1, 100, 10, 5, 3, "[]", "", "单篇复盘:" + POST_ID, "uk_" + POST_ID, NOW);
        when(analyticsService.generateSinglePostReview(USER, POST_ID)).thenReturn(record);

        mockMvc.perform(post("/api/social-posts/{id}/review", POST_ID)
                        .header("X-Bot-User-Id", USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void getCurrentStrategy_noStrategy() throws Exception {
        when(analyticsService.getCurrentStrategy(USER)).thenThrow(new IllegalArgumentException("NO_ACTIVE_STRATEGY"));

        mockMvc.perform(get("/api/content-strategies/current")
                        .header("X-Bot-User-Id", USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.message").value("NO_ACTIVE_STRATEGY"));
    }

    @Test
    void approveStrategy_notOwned() throws Exception {
        when(analyticsService.approveStrategy(USER, STRATEGY_ID))
                .thenThrow(new IllegalArgumentException("STRATEGY_NOT_OWNED"));

        mockMvc.perform(post("/api/content-strategies/{id}/approve", STRATEGY_ID)
                        .header("X-Bot-User-Id", USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.message").value("STRATEGY_NOT_OWNED"));
    }

    @Test
    void legacyUserHeaderIsRejected() throws Exception {
        mockMvc.perform(get("/api/content-strategies/current")
                        .header("X-Ilink-User-Id", USER))
                .andExpect(status().isBadRequest());
    }
}
