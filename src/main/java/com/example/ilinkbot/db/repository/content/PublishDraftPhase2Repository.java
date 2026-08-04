package com.example.ilinkbot.db.repository.content;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 复用 publish_draft 表：第二阶段草稿生成与审核（幂等 unique_key + 乐观锁 version）。 */
@Repository
@RequiredArgsConstructor
public class PublishDraftPhase2Repository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public DraftRow insert(long userId, String title, String body, String topicTagsJson, String coverCopy,
            String uniqueKey, String platformType, String source) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO publish_draft
                    (user_id, title, body, topic_tags_json, cover_copy, status, platform_type, unique_key,
                     source, generation_version, knowledge_citations_json, version, created_at, updated_at)
                VALUES
                    (:userId, :title, :body, :topicTags, :coverCopy, 'GENERATING', :platformType, :uniqueKey,
                     :source, 1, '[]', 1, :now, :now)
                RETURNING *
                """, params(userId, title, body, topicTagsJson, coverCopy, uniqueKey, platformType, source),
                (rs, rowNum) -> mapRow(rs));
    }

    public Optional<DraftRow> findByUniqueKey(long userId, String uniqueKey) {
        List<DraftRow> rows = jdbcTemplate.query(
                "SELECT * FROM publish_draft WHERE user_id = :userId AND unique_key = :uniqueKey",
                new MapSqlParameterSource("userId", userId).addValue("uniqueKey", uniqueKey),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public Optional<DraftRow> findById(long userId, long draftId) {
        List<DraftRow> rows = jdbcTemplate.query(
                "SELECT * FROM publish_draft WHERE user_id = :userId AND id = :draftId",
                new MapSqlParameterSource("userId", userId).addValue("draftId", draftId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    /** 乐观锁更新：version 不匹配拒绝覆盖。 */
    public boolean updateFieldsWithVersion(long draftId, long userId, long expectedVersion,
            String title, String body, String topicTagsJson, String coverCopy, String status) {
        int updated = jdbcTemplate.update("""
                UPDATE publish_draft
                SET title = :title, body = :body, topic_tags_json = :topicTags, cover_copy = :coverCopy,
                    status = :status, generation_version = generation_version + 1,
                    updated_at = :now, version = version + 1
                WHERE id = :draftId AND user_id = :userId AND version = :expectedVersion
                """, new MapSqlParameterSource("draftId", draftId)
                .addValue("userId", userId)
                .addValue("expectedVersion", expectedVersion)
                .addValue("title", title)
                .addValue("body", body)
                .addValue("topicTags", topicTagsJson)
                .addValue("coverCopy", coverCopy)
                .addValue("status", status)
                .addValue("now", java.time.Instant.now().toString()));
        return updated == 1;
    }

    public boolean updateStatus(long draftId, long userId, String status) {
        int updated = jdbcTemplate.update("""
                UPDATE publish_draft
                SET status = :status, updated_at = :now, version = version + 1
                WHERE id = :draftId AND user_id = :userId
                """, new MapSqlParameterSource("draftId", draftId)
                .addValue("userId", userId).addValue("status", status)
                .addValue("now", java.time.Instant.now().toString()));
        return updated == 1;
    }

    private MapSqlParameterSource params(long userId, String title, String body, String topicTagsJson,
            String coverCopy, String uniqueKey, String platformType, String source) {
        return new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("title", title == null ? "" : title)
                .addValue("body", body == null ? "" : body)
                .addValue("topicTags", topicTagsJson == null ? "[]" : topicTagsJson)
                .addValue("coverCopy", coverCopy == null ? "" : coverCopy)
                .addValue("uniqueKey", uniqueKey)
                .addValue("platformType", platformType == null ? "XIAOHONGSHU" : platformType)
                .addValue("source", source == null ? "WEEKLY_DAY_PLAN" : source)
                .addValue("now", java.time.Instant.now().toString());
    }

    public record DraftRow(
            long id, long userId, String title, String body, String topicTagsJson, String coverCopy,
            String status, String platformType, String uniqueKey, String source, long version,
            int generationVersion) {
    }

    private DraftRow mapRow(ResultSet rs) throws SQLException {
        return new DraftRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getString("topic_tags_json"),
                rs.getString("cover_copy"),
                rs.getString("status"),
                rs.getString("platform_type"),
                rs.getString("unique_key"),
                rs.getString("source"),
                rs.getLong("version"),
                rs.getInt("generation_version"));
    }
}
