package com.example.ilinkbot.service.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import com.example.ilinkbot.db.model.analytics.MetricsSnapshotRecord;
import com.example.ilinkbot.db.model.analytics.SocialPostRecord;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;
import com.example.ilinkbot.model.blogger.MyNoteTrafficResult;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpClient;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MyNoteMetricsServiceTests {

    private static final String PROFILE_JSON = """
            {
              "userBasicInfo": {"userId": "u1"},
              "interactions": [],
              "feeds": [
                {
                  "id": "note-1",
                  "xsecToken": "tok-1",
                  "modelType": "note",
                  "noteCard": {
                    "displayTitle": "减脂餐Day1",
                    "interactInfo": {"likedCount": "123", "collectedCount": "45", "commentCount": "6", "sharedCount": "2"}
                  }
                },
                {
                  "id": "note-2",
                  "xsecToken": "tok-2",
                  "modelType": "note",
                  "noteCard": {
                    "displayTitle": "探店日记",
                    "interactInfo": {"likedCount": "1.2万", "collectedCount": "3.5千", "commentCount": "88", "sharedCount": "10"}
                  }
                },
                {
                  "id": "note-3",
                  "modelType": "note",
                  "noteCard": {
                    "displayTitle": "第三篇",
                    "interactInfo": {"likedCount": "7", "collectedCount": "1", "commentCount": "0", "sharedCount": "0"}
                  }
                }
              ]
            }
            """;

    private static final String DETAIL_JSON = """
            {
              "feed_id": "note-1",
              "data": {
                "note": {
                  "interactInfo": {
                    "likedCount": "999",
                    "collectedCount": "88",
                    "commentCount": "7",
                    "sharedCount": "3"
                  }
                }
              }
            }
            """;

    private XiaohongshuMcpProperties properties;
    private XiaohongshuMcpClient mcpClient;
    private BotUserResolver userResolver;
    private SocialPostRepository socialPostRepository;
    private AnalyticsService analyticsService;
    private MyNoteMetricsService service;

    @BeforeEach
    void setUp() {
        properties = mock(XiaohongshuMcpProperties.class);
        mcpClient = mock(XiaohongshuMcpClient.class);
        userResolver = mock(BotUserResolver.class);
        socialPostRepository = mock(SocialPostRepository.class);
        analyticsService = mock(AnalyticsService.class);
        service = new MyNoteMetricsService(properties, mcpClient, userResolver,
                socialPostRepository, analyticsService, new ObjectMapper());

        when(properties.isEnabled()).thenReturn(true);
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        when(mcpClient.getMyProfile()).thenReturn(PROFILE_JSON);
        when(mcpClient.getFeedDetail(anyString(), anyString())).thenReturn(DETAIL_JSON);
        when(socialPostRepository.findByUserIdAndNoteId(anyLong(), anyString()))
                .thenReturn(Optional.empty());
        when(analyticsService.registerPublishedPost(anyString(), any(), anyString(), anyString()))
                .thenAnswer(invocation -> new SocialPostRecord(100L, 7L, null,
                        invocation.getArgument(2), "XIAOHONGSHU",
                        OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now()));
        when(analyticsService.saveMetricsSnapshot(anyString(), anyLong(), anyInt(), anyInt(),
                anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(new MetricsSnapshotRecord(1L, 7L, 100L, 0, 0, 0, 0, 0, 0,
                        OffsetDateTime.now(), "key", OffsetDateTime.now()));
    }

    @Test
    void parsesAndPersistsMyNoteMetrics() {
        MyNoteTrafficResult result = service.queryMyNoteMetrics("wx-user", null);

        assertThat(result.success()).isTrue();
        assertThat(result.noteCount()).isEqualTo(3);
        assertThat(result.notes().get(0).title()).isEqualTo("减脂餐Day1");
        assertThat(result.notes().get(0).likeCount()).isEqualTo(999);
        assertThat(result.notes().get(0).collectCount()).isEqualTo(88);
        assertThat(result.notes().get(0).commentCount()).isEqualTo(7);
        assertThat(result.notes().get(0).shareCount()).isEqualTo(3);
        assertThat(result.notes().get(0).noteUrl()).startsWith("https://www.xiaohongshu.com/explore/note-1");
        assertThat(result.notes().get(1).likeCount()).isEqualTo(999);
        assertThat(result.notes().get(1).collectCount()).isEqualTo(88);
        verify(analyticsService, org.mockito.Mockito.times(3))
                .registerPublishedPost(anyString(), any(), anyString(), anyString());
        verify(analyticsService, org.mockito.Mockito.times(3))
                .saveMetricsSnapshot(anyString(), anyLong(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void limitsNotesToRequestedCount() {
        MyNoteTrafficResult result = service.queryMyNoteMetrics("wx-user", 2);

        assertThat(result.noteCount()).isEqualTo(2);
        assertThat(result.notes()).extracting(n -> n.noteId()).containsExactly("note-1", "note-2");
    }

    @Test
    void returnsCleanFailureWhenMcpDisabled() {
        when(properties.isEnabled()).thenReturn(false);

        MyNoteTrafficResult result = service.queryMyNoteMetrics("wx-user", null);

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("XHS_MCP_DISABLED");
        verify(mcpClient, never()).getMyProfile();
    }

    @Test
    void fallsBackToProfileCountsWhenDetailFetchFails() {
        when(mcpClient.getFeedDetail(anyString(), anyString()))
                .thenThrow(new RuntimeException("mcp down"));

        MyNoteTrafficResult result = service.queryMyNoteMetrics("wx-user", null);

        assertThat(result.success()).isTrue();
        assertThat(result.notes().get(0).likeCount()).isEqualTo(123);
        assertThat(result.notes().get(0).collectCount()).isEqualTo(45);
        assertThat(result.notes().get(0).commentCount()).isEqualTo(6);
        assertThat(result.notes().get(0).shareCount()).isEqualTo(2);
    }

    @Test
    void parsesWanAndThousandsCounts() {
        assertThat(MyNoteMetricsService.parseCount("1.2万")).isEqualTo(12_000);
        assertThat(MyNoteMetricsService.parseCount("3.5千")).isEqualTo(3_500);
        assertThat(MyNoteMetricsService.parseCount("123")).isEqualTo(123);
        assertThat(MyNoteMetricsService.parseCount("1,200")).isEqualTo(1_200);
        assertThat(MyNoteMetricsService.parseCount("abc")).isZero();
        assertThat(MyNoteMetricsService.parseCount("")).isZero();
    }
}
