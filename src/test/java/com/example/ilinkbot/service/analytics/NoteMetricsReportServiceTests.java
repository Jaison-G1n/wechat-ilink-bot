package com.example.ilinkbot.service.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.NoteReportProperties;
import com.example.ilinkbot.db.model.analytics.MetricsSnapshotRecord;
import com.example.ilinkbot.db.model.analytics.SocialPostRecord;
import com.example.ilinkbot.db.repository.analytics.MetricsSnapshotRepository;
import com.example.ilinkbot.db.repository.analytics.NoteMetricsReportRepository;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;
import com.example.ilinkbot.model.blogger.MyNoteMetrics;
import com.example.ilinkbot.model.blogger.MyNoteTrafficResult;
import com.example.ilinkbot.model.blogger.NoteMetricsReport;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NoteMetricsReportServiceTests {

    private MyNoteMetricsService myNoteMetricsService;
    private BotUserResolver userResolver;
    private SocialPostRepository socialPostRepository;
    private MetricsSnapshotRepository metricsSnapshotRepository;
    private NoteMetricsReportService service;

    @BeforeEach
    void setUp() {
        myNoteMetricsService = mock(MyNoteMetricsService.class);
        userResolver = mock(BotUserResolver.class);
        socialPostRepository = mock(SocialPostRepository.class);
        metricsSnapshotRepository = mock(MetricsSnapshotRepository.class);
        service = new NoteMetricsReportService(myNoteMetricsService, userResolver,
                socialPostRepository, metricsSnapshotRepository, new NoteReportProperties(),
                mock(NoteMetricsReportRepository.class), new ObjectMapper());

        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        when(myNoteMetricsService.queryMyNoteMetrics(anyString(), anyInt())).thenReturn(
                MyNoteTrafficResult.success(List.of(
                        new MyNoteMetrics("note-1", "减脂餐Day1",
                                "https://www.xiaohongshu.com/explore/note-1?xsec_token=t", 200, 50, 20, 5),
                        new MyNoteMetrics("note-2", "探店日记",
                                "https://www.xiaohongshu.com/explore/note-2?xsec_token=t", 80, 10, 2, 1))));
    }

    private MetricsSnapshotRecord snapshot(long postId, int likes, int collects,
            int comments, int shares, String time) {
        return new MetricsSnapshotRecord(1L, 7L, postId, 0, likes, collects, comments, shares,
                0, OffsetDateTime.parse(time), "k-" + postId + "-" + likes, OffsetDateTime.now());
    }

    @Test
    void buildsReportWithTotalsAndTopGainers() {
        SocialPostRecord post1 = post(1L, "https://www.xiaohongshu.com/explore/note-1?xsec_token=t");
        SocialPostRecord post2 = post(2L, "https://www.xiaohongshu.com/explore/note-2?xsec_token=t");
        when(socialPostRepository.findByUserId(7L)).thenReturn(List.of(post1, post2));
        when(metricsSnapshotRepository.findByPostId(1L)).thenReturn(List.of(
                snapshot(1L, 200, 50, 20, 5, OffsetDateTime.now().minusDays(1).toString()),
                snapshot(1L, 120, 30, 10, 2, OffsetDateTime.now().minusDays(6).toString())));
        when(metricsSnapshotRepository.findByPostId(2L)).thenReturn(List.of(
                snapshot(2L, 80, 10, 2, 1, OffsetDateTime.now().minusDays(2).toString())));

        NoteMetricsReport report = service.buildReport("wx-user", 7);

        assertThat(report.success()).isTrue();
        assertThat(report.noteCount()).isEqualTo(2);
        assertThat(report.totalLikes()).isEqualTo(280);
        assertThat(report.totalCollects()).isEqualTo(60);
        assertThat(report.totalComments()).isEqualTo(22);
        assertThat(report.totalShares()).isEqualTo(6);
        assertThat(report.topGainers()).hasSize(2);
        assertThat(report.topGainers().getFirst().title()).isEqualTo("减脂餐Day1");
        assertThat(report.topGainers().getFirst().likeGrowth()).isEqualTo(80);
        assertThat(report.text()).contains("增长最快").contains("减脂餐Day1");
    }

    @Test
    void failsCleanlyWhenNoRegisteredPosts() {
        when(socialPostRepository.findByUserId(7L)).thenReturn(List.of());

        NoteMetricsReport report = service.buildReport("wx-user", 7);

        assertThat(report.success()).isFalse();
        assertThat(report.errorCode()).isEqualTo("NO_POSTS");
    }

    @Test
    void buildsReportFromExistingSnapshotsWhenRefreshFails() {
        when(myNoteMetricsService.queryMyNoteMetrics(anyString(), anyInt()))
                .thenThrow(new RuntimeException("mcp down"));
        SocialPostRecord post1 = post(1L, "https://www.xiaohongshu.com/explore/note-1?xsec_token=t");
        when(socialPostRepository.findByUserId(7L)).thenReturn(List.of(post1));
        when(metricsSnapshotRepository.findByPostId(1L)).thenReturn(List.of(
                snapshot(1L, 200, 50, 20, 5, OffsetDateTime.now().minusDays(1).toString())));

        NoteMetricsReport report = service.buildReport("wx-user", 7);

        assertThat(report.success()).isTrue();
        assertThat(report.noteCount()).isEqualTo(1);
        assertThat(report.totalLikes()).isEqualTo(200);
    }

    private SocialPostRecord post(long id, String url) {
        return new SocialPostRecord(id, 7L, null, url, "XIAOHONGSHU",
                OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now());
    }
}
