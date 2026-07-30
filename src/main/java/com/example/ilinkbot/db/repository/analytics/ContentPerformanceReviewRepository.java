package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.ContentPerformanceReviewRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class ContentPerformanceReviewRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ContentPerformanceReviewRecord insert(long userId,  Long postId,String reviewPeriodStart,
            String reviewPeriodEnd, int totalPosts, int avgViews, int avgLikes,
            int avgCollects, int avgComments, String topTopicsJson,
            String improvementSuggestions, String reviewSummary, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO content_performance_review(user_id,post_id, review_period_start,
                    review_period_end, total_posts, avg_views, avg_likes,
                    avg_collects, avg_comments, top_topics_json,
                    improvement_suggestions, review_summary, unique_key)
                VALUES (:userId, :postId,:reviewPeriodStart, :reviewPeriodEnd,
                    :totalPosts, :avgViews, :avgLikes,
                    :avgCollects, :avgComments, :topTopicsJson,
                    :improvementSuggestions, :reviewSummary, :uniqueKey)
                RETURNING *
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("postId", postId)
                .addValue("reviewPeriodStart", reviewPeriodStart)
                .addValue("reviewPeriodEnd", reviewPeriodEnd)
                .addValue("totalPosts", totalPosts)
                .addValue("avgViews", avgViews)
                .addValue("avgLikes", avgLikes)
                .addValue("avgCollects", avgCollects)
                .addValue("avgComments", avgComments)
                .addValue("topTopicsJson", topTopicsJson)
                .addValue("improvementSuggestions", improvementSuggestions)
                .addValue("reviewSummary", reviewSummary)
                .addValue("uniqueKey", uniqueKey),
                this::mapRow);
    }

    public Optional<ContentPerformanceReviewRecord> findById(long id) {
        return jdbc.query("SELECT * FROM content_performance_review WHERE id=:id",
                Map.of("id", id), this::mapRow).stream().findFirst();
    }

    public List<ContentPerformanceReviewRecord> findByUserId(long userId) {
        return jdbc.query("""
                SELECT * FROM content_performance_review WHERE user_id=:userId
                ORDER BY review_period_start DESC
                """, Map.of("userId", userId), this::mapRow);
    }

    public Optional<ContentPerformanceReviewRecord> findByUniqueKey(long userId, String uniqueKey) {
        return jdbc.query("""
                SELECT * FROM content_performance_review
                WHERE user_id=:userId AND unique_key=:uniqueKey
                """, Map.of("userId", userId, "uniqueKey", uniqueKey), this::mapRow).stream().findFirst();
    }

    private ContentPerformanceReviewRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ContentPerformanceReviewRecord(
                rs.getLong("id"),
                getLongOrNull(rs, "post_id"),
                rs.getLong("user_id"),
                rs.getString("review_period_start"),
                rs.getString("review_period_end"),
                rs.getInt("total_posts"),
                rs.getInt("avg_views"),
                rs.getInt("avg_likes"),
                rs.getInt("avg_collects"),
                rs.getInt("avg_comments"),
                rs.getString("top_topics_json"),
                rs.getString("improvement_suggestions"),
                rs.getString("review_summary"),
                rs.getString("unique_key"),
                parseTimestamp(rs, "created_at"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }

    private Long getLongOrNull(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : val;
    }
}
