package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.CommentFeedbackRecord;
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
 public class CommentFeedbackRepository {
    public Optional<CommentFeedbackRecord> findByContentHash(String contentHash) {
        return jdbc.query("SELECT * FROM comment_feedback WHERE content_hash=:hash",
                Map.of("hash", contentHash), this::mapRow).stream().findFirst();
    }

    public Optional<CommentFeedbackRecord> findByPostIdAndContentHash(long postId, String contentHash) {
        return jdbc.query("SELECT * FROM comment_feedback WHERE post_id=:postId AND content_hash=:contentHash",
                Map.of("postId", postId, "contentHash", contentHash), this::mapRow).stream().findFirst();
    }

    private final NamedParameterJdbcTemplate jdbc;

    public CommentFeedbackRecord insert(
            long userId,
            long postId,
            String anonymousId,
            String content,
            String contentHash,
            String sentiment,
            String labelTagsJson) {

        return jdbc.queryForObject("""
                INSERT INTO comment_feedback(
                    user_id,
                    post_id,
                    anonymous_id,
                    content,
                    content_hash,
                    sentiment,
                    label_tags_json
                )
                VALUES (
                    :userId,
                    :postId,
                    :anonymousId,
                    :content,
                    :contentHash,
                    :sentiment,
                    :labelTagsJson
                )
                RETURNING *
                """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("postId", postId)
                        .addValue("anonymousId", anonymousId)
                        .addValue("content", content)
                        .addValue("contentHash", contentHash)
                        .addValue("sentiment", sentiment)
                        .addValue("labelTagsJson", labelTagsJson),
                this::mapRow);
    }

    private CommentFeedbackRecord mapRow(ResultSet rs, int rowNum)
            throws SQLException {

        return new CommentFeedbackRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getLong("post_id"),
                rs.getString("anonymous_id"),
                rs.getString("content"),
                rs.getString("content_hash"),
                rs.getString("sentiment"),
                rs.getString("label_tags_json"),
                parseTimestamp(rs, "created_at")
        );
    }


    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
