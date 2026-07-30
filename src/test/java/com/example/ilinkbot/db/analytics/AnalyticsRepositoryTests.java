package com.example.ilinkbot.db.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.OffsetDateTime;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.example.ilinkbot.db.repository.analytics.CommentFeedbackRepository;
import com.example.ilinkbot.db.repository.analytics.ContentPerformanceReviewRepository;
import com.example.ilinkbot.db.repository.analytics.MetricsSnapshotRepository;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;

class AnalyticsRepositoryTests {

    @TempDir Path tempDir;
    private DataSource ds;
    private NamedParameterJdbcTemplate jdbc;

    private CommentFeedbackRepository commentRepo;
    private ContentPerformanceReviewRepository reviewRepo;
    private MetricsSnapshotRepository metricsRepo;
    private SocialPostRepository socialRepo;

    @BeforeEach
    void setUp() {
        ds = new DriverManagerDataSource("jdbc:sqlite:" + tempDir.resolve("test.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new NamedParameterJdbcTemplate(ds);
        commentRepo = new CommentFeedbackRepository(jdbc);
        reviewRepo = new ContentPerformanceReviewRepository(jdbc);
        metricsRepo = new MetricsSnapshotRepository(jdbc);
        socialRepo = new SocialPostRepository(jdbc);

        try (Connection c = DataSourceUtils.getConnection(ds); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO bot_user(id, ilink_user_id) VALUES (1, 'u1')");
            st.executeUpdate("INSERT INTO social_post(id, user_id, post_url, published_at) VALUES (1, 1, 'http://a.com', datetime('now'))");
            st.executeUpdate("INSERT INTO social_post(id, user_id, post_url, published_at) VALUES (2, 1, 'http://b.com', datetime('now'))");
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    // ---- CommentFeedbackRepository ----

    @Test
    void commentFindByPostIdAndContentHash() {
        commentRepo.insert(1L, 1L, "anon1", "hello", "hash_abc", "POSITIVE", "[]");
        var found = commentRepo.findByPostIdAndContentHash(1L, "hash_abc");
        assertThat(found).isPresent();
        assertThat(found.get().anonymousId()).isEqualTo("anon1");
    }

    @Test
    void commentSameContentDifferentPost() {
        commentRepo.insert(1L, 1L, "anon1", "hello", "hash_abc", "POSITIVE", "[]");
        commentRepo.insert(1L, 2L, "anon1", "hello", "hash_abc", "NEUTRAL", "[]");

        var p1 = commentRepo.findByPostIdAndContentHash(1L, "hash_abc");
        var p2 = commentRepo.findByPostIdAndContentHash(2L, "hash_abc");
        assertThat(p1).isPresent();
        assertThat(p2).isPresent();
        assertThat(p1.get().postId()).isEqualTo(1L);
        assertThat(p2.get().postId()).isEqualTo(2L);
    }

    // ---- ContentPerformanceReviewRepository ----

    @Test
    void reviewInsertWithPostId() {
        var record = reviewRepo.insert(1L, 10L, "2026-07-27", "2026-07-27", 1, 100, 10, 5, 3, "[]", "notes", "summary", "uk1");
        assertThat(record.id()).isPositive();
        assertThat(record.postId()).isEqualTo(10L);
    }

    @Test
    void reviewInsertWithNullPostId() {
        var record = reviewRepo.insert(1L, null, "2026-07-27", "2026-07-27", 2, 50, 5, 2, 1, "[]", "", "agg", "uk_agg");
        assertThat(record.id()).isPositive();
        assertThat(record.postId()).isNull();
    }

    // ---- MetricsSnapshotRepository ----

    @Test
    void metricsUniqueKeyIdempotent() {
        metricsRepo.insert(1L, 1L, 100, 10, 5, 3, 2, 1, "2026-07-27T10:00:00+08:00", "mk1");
        var dup = metricsRepo.findByPostIdAndUniqueKey(1L, "mk1");
        assertThat(dup).isPresent();
        assertThat(dup.get().viewCount()).isEqualTo(100);
    }
}