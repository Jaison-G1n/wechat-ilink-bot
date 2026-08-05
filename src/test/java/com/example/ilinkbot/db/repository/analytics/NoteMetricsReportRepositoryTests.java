package com.example.ilinkbot.db.repository.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.model.analytics.NoteMetricsReportRecord;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NoteMetricsReportRepositoryTests {

    @TempDir
    Path tempDir;

    private NoteMetricsReportRepository repository;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "note-report.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        repository = new NoteMetricsReportRepository(SkillRuntimeTestSupport.jdbc(dataSource));
    }

    @Test
    void upsertOverwritesSameUserAndDate() {
        repository.upsert(record(1L, "2026-08-04", "第一版"));
        repository.upsert(record(1L, "2026-08-04", "第二版"));

        var row = repository.findByUserAndDate(1L, "2026-08-04").orElseThrow();
        assertThat(row.reportText()).isEqualTo("第二版");
    }

    @Test
    void findLatestByUserReturnsNewestDate() {
        repository.upsert(record(1L, "2026-08-03", "周三"));
        repository.upsert(record(1L, "2026-08-05", "周五"));
        repository.upsert(record(1L, "2026-08-04", "周四"));
        repository.upsert(record(2L, "2026-08-05", "别人"));

        var latest = repository.findLatestByUser(1L).orElseThrow();
        assertThat(latest.reportDate()).isEqualTo("2026-08-05");
        assertThat(latest.reportText()).isEqualTo("周五");
    }

    @Test
    void findByUserAndDateMissesOtherUser() {
        repository.upsert(record(1L, "2026-08-04", "我的"));
        assertThat(repository.findByUserAndDate(2L, "2026-08-04")).isEmpty();
    }

    private NoteMetricsReportRecord record(long userId, String date, String text) {
        return new NoteMetricsReportRecord(0, userId, date, 7, 3, 10, 5, 2, 1,
                "[]", text, null, null);
    }
}
