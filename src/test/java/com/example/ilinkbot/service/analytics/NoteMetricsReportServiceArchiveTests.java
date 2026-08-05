package com.example.ilinkbot.service.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.NoteReportProperties;
import com.example.ilinkbot.db.repository.analytics.MetricsSnapshotRepository;
import com.example.ilinkbot.db.repository.analytics.NoteMetricsReportRepository;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;
import com.example.ilinkbot.model.blogger.NoteMetricsReport;
import com.example.ilinkbot.model.blogger.NoteMetricsReport.NoteGain;
import com.example.ilinkbot.model.blogger.SavedNoteMetricsReport;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NoteMetricsReportServiceArchiveTests {

    @TempDir
    Path tempDir;

    private final BotUserResolver userResolver = mock(BotUserResolver.class);
    private final MyNoteMetricsService myNoteMetricsService = mock(MyNoteMetricsService.class);
    private final SocialPostRepository socialPostRepository = mock(SocialPostRepository.class);
    private final MetricsSnapshotRepository metricsSnapshotRepository = mock(MetricsSnapshotRepository.class);

    private NoteMetricsReportRepository reportRepository;
    private NoteMetricsReportService service;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "archive.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        reportRepository = new NoteMetricsReportRepository(SkillRuntimeTestSupport.jdbc(dataSource));
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(1L);
        service = new NoteMetricsReportService(myNoteMetricsService, userResolver,
                socialPostRepository, metricsSnapshotRepository, new NoteReportProperties(),
                reportRepository, SkillRuntimeTestSupport.mapper());
    }

    @Test
    void savedReportCanBeQueriedByDateAndAsLatest() {
        service.saveReport("wx-user", report("第一份日报"));

        SavedNoteMetricsReport latest = service.findSavedReport("wx-user", null);
        assertThat(latest.success()).isTrue();
        assertThat(latest.text()).isEqualTo("第一份日报");
        assertThat(latest.reportDate()).isNotBlank();

        SavedNoteMetricsReport byDate = service.findSavedReport("wx-user", latest.reportDate());
        assertThat(byDate.success()).isTrue();
        assertThat(byDate.text()).isEqualTo("第一份日报");
    }

    @Test
    void missingDateReturnsFailure() {
        SavedNoteMetricsReport missing = service.findSavedReport("wx-user", "2026-08-01");
        assertThat(missing.success()).isFalse();
        assertThat(missing.errorCode()).isEqualTo("REPORT_NOT_FOUND");
    }

    @Test
    void failedReportIsNotArchived() {
        service.saveReport("wx-user", NoteMetricsReport.failure("NO_POSTS", "没有笔记"));
        assertThat(service.findSavedReport("wx-user", null).success()).isFalse();
    }

    private NoteMetricsReport report(String text) {
        return NoteMetricsReport.success(7, 3, 10, 5, 2, 1,
                List.of(new NoteGain("标题", "http://xhs/explore/1", 2, 1, 0, 0)), text);
    }
}
