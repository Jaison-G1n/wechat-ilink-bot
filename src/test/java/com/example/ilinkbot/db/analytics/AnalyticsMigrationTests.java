package com.example.ilinkbot.db.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class AnalyticsMigrationTests {

    @TempDir Path tempDir;

    private DataSource createMigratedDb() {
        var ds = new DriverManagerDataSource("jdbc:sqlite:" + tempDir.resolve("test.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        return ds;
    }

    @Test
    void contentPerformanceReviewHasAllRequiredColumns() throws Exception {
        DataSource ds = createMigratedDb();
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            var cols = columns(st, "content_performance_review");
            assertThat(cols).contains(
                    "id", "post_id", "user_id",
                    "review_period_start", "review_period_end",
                    "total_posts", "avg_views", "avg_likes", "avg_collects", "avg_comments",
                    "top_topics_json", "improvement_suggestions", "review_summary",
                    "unique_key", "created_at");
        }
    }

    @Test
    void contentPerformanceReviewHasUniqueConstraint() throws Exception {
        DataSource ds = createMigratedDb();
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            var idx = indexNames(st, "content_performance_review");
            assertThat(idx).anyMatch(n -> n.contains("cpr_unique"));
        }
    }

    @Test
    void contentPerformanceReviewInsertAndQuery() throws Exception {
        DataSource ds = createMigratedDb();
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO content_performance_review(user_id, post_id,
                        review_period_start, review_period_end, total_posts, avg_views,
                        avg_likes, avg_collects, avg_comments, top_topics_json,
                        improvement_suggestions, review_summary, unique_key)
                    VALUES (1, 10, '2026-07-27', '2026-07-27', 1, 100,
                        10, 5, 3, '[]',
                        'suggestions', 'review', 'key_1')
                    """);
            assertThat(scalar(st, "SELECT COUNT(*) FROM content_performance_review")).isEqualTo("1");
            assertThat(scalar(st, "SELECT post_id FROM content_performance_review WHERE unique_key='key_1'")).isEqualTo("10");
        }
    }

    @Test
    void uniqueKeyPreventsDuplicate() throws Exception {
        DataSource ds = createMigratedDb();
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO content_performance_review(user_id, review_period_start,
                        review_period_end, total_posts, unique_key)
                    VALUES (1, '2026-07-27', '2026-07-27', 1, 'dup')
                    """);
            boolean failed = false;
            try {
                st.executeUpdate("""
                        INSERT INTO content_performance_review(user_id, review_period_start,
                            review_period_end, total_posts, unique_key)
                        VALUES (1, '2026-07-27', '2026-07-27', 1, 'dup')
                        """);
            } catch (Exception e) { failed = true; }
            org.junit.jupiter.api.Assertions.assertTrue(failed);
            assertThat(scalar(st, "SELECT COUNT(*) FROM content_performance_review")).isEqualTo("1");
        }
    }

    private List<String> columns(Statement st, String t) throws Exception {
        var list = new ArrayList<String>();
        try (var rs = st.executeQuery("PRAGMA table_info(" + t + ")")) { while (rs.next()) list.add(rs.getString("name")); }
        return list;
    }
    private List<String> indexNames(Statement st, String t) throws Exception {
        var list = new ArrayList<String>();
        try (var rs = st.executeQuery("PRAGMA index_list(" + t + ")")) { while (rs.next()) list.add(rs.getString("name")); }
        return list;
    }
    private String scalar(Statement st, String sql) throws Exception {
        try (var rs = st.executeQuery(sql)) { return rs.next() ? rs.getString(1) : null; }
    }
}