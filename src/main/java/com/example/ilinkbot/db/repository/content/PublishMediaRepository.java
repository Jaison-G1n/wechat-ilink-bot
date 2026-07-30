package com.example.ilinkbot.db.repository.content;

import com.example.ilinkbot.db.model.content.PublishMediaRecord;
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
import org.springframework.util.StringUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PublishMediaRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public PublishMediaRecord insert(long draftId, String mediaUrl, String imagePrompt, String mediaType, int sortOrder) {
        return jdbc.queryForObject("""
                INSERT INTO publish_media(draft_id, media_url, image_prompt, media_type, sort_order)
                VALUES (:draftId, :mediaUrl, :imagePrompt, :mediaType, :sortOrder)
                RETURNING *
                """, params(draftId, mediaUrl, imagePrompt, mediaType, sortOrder), this::mapRow);
    }

    public List<PublishMediaRecord> findByDraftId(long draftId) {
        return jdbc.query("""
                SELECT * FROM publish_media WHERE draft_id=:draftId ORDER BY sort_order
                """, Map.of("draftId", draftId), this::mapRow);
    }

    public int deleteByDraftId(long draftId) {
        return jdbc.update("DELETE FROM publish_media WHERE draft_id=:draftId",
                Map.of("draftId", draftId));
    }

    public int updateSortOrder(long id, int sortOrder) {
        return jdbc.update("UPDATE publish_media SET sort_order=:sortOrder WHERE id=:id",
                Map.of("id", id, "sortOrder", sortOrder));
    }

    public List<PublishMediaRecord> findByDraftIdAndUserId(long draftId, long userId) {
        return jdbc.query("""
                SELECT m.* FROM publish_media m
                JOIN publish_draft d ON m.draft_id = d.id
                WHERE m.draft_id=:draftId AND d.user_id=:userId
                ORDER BY m.sort_order
                """, Map.of("draftId", draftId, "userId", userId), this::mapRow);
    }

    public Optional<PublishMediaRecord> findByDraftIdAndUrl(long draftId, String mediaUrl) {
        return jdbc.query("""
                SELECT * FROM publish_media WHERE draft_id=:draftId AND media_url=:mediaUrl
                """, Map.of("draftId", draftId, "mediaUrl", mediaUrl), this::mapRow).stream().findFirst();
    }

    private MapSqlParameterSource params(long draftId, String mediaUrl, String imagePrompt,
            String mediaType, int sortOrder) {
        return new MapSqlParameterSource()
                .addValue("draftId", draftId)
                .addValue("mediaUrl", mediaUrl)
                .addValue("imagePrompt", imagePrompt)
                .addValue("mediaType", mediaType)
                .addValue("sortOrder", sortOrder);
    }

    private PublishMediaRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new PublishMediaRecord(
                rs.getLong("id"),
                rs.getLong("draft_id"),
                rs.getString("media_url"),
                rs.getString("image_prompt"),
                rs.getString("media_type"),
                rs.getInt("sort_order"),
                parseTimestamp(rs, "created_at"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
