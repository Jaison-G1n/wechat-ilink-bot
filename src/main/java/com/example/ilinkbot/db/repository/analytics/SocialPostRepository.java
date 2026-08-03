package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.SocialPostRecord;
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
public class SocialPostRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public SocialPostRecord insert(long userId, Long draftId, String postUrl,
            String platformType, String publishedAt) {
        return jdbc.queryForObject("""
                INSERT INTO social_post(user_id, draft_id, post_url,
                    platform_type, published_at)
                VALUES (:userId, :draftId, :postUrl,
                    :platformType, :publishedAt)
                RETURNING *
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("draftId", draftId)
                .addValue("postUrl", postUrl)
                .addValue("platformType", platformType)
                .addValue("publishedAt", publishedAt),
                this::mapRow);
    }

    public Optional<SocialPostRecord> findById(long id) {
        return jdbc.query("SELECT * FROM social_post WHERE id=:id",
                Map.of("id", id), this::mapRow).stream().findFirst();
    }

    public List<SocialPostRecord> findByUserId(long userId) {
        return jdbc.query("""
                SELECT * FROM social_post WHERE user_id=:userId ORDER BY published_at DESC
                """, Map.of("userId", userId), this::mapRow);
    }

    public List<SocialPostRecord> findByDraftId(long draftId) {
        return jdbc.query("""
                SELECT * FROM social_post WHERE draft_id=:draftId ORDER BY published_at DESC
                """, Map.of("draftId", draftId), this::mapRow);
    }

    /** 按小红书笔记 ID（出现在 explore 链接中）匹配已登记帖子。 */
    public Optional<SocialPostRecord> findByUserIdAndNoteId(long userId, String noteId) {
        return jdbc.query("""
                SELECT * FROM social_post
                WHERE user_id=:userId AND post_url LIKE :pattern
                ORDER BY id DESC LIMIT 1
                """, Map.of("userId", userId, "pattern", "%/explore/" + noteId + "%"), this::mapRow)
                .stream().findFirst();
    }

    private SocialPostRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new SocialPostRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                getLongOrNull(rs, "draft_id"),
                rs.getString("post_url"),
                rs.getString("platform_type"),
                parseTimestamp(rs, "published_at"),
                parseTimestamp(rs, "created_at"),
                parseTimestamp(rs, "updated_at"));
    }

    private Long getLongOrNull(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : val;
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
