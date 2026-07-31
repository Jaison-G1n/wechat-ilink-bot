package com.example.ilinkbot.db.repository.content;

import com.example.ilinkbot.db.model.content.PublishDraftRecord;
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
public class PublishDraftRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public PublishDraftRecord insert(long userId, Long dailyContentPlanId, String title, String body,
            String topicTagsJson, String coverCopy, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO publish_draft(user_id, daily_content_plan_id, title, body,
                    topic_tags_json, cover_copy, unique_key)
                VALUES (:userId, :dailyContentPlanId, :title, :body,
                    :topicTagsJson, :coverCopy, :uniqueKey)
                RETURNING *
                """, params(userId, dailyContentPlanId, title, body, topicTagsJson, coverCopy, uniqueKey),
                this::mapRow);
    }

    public Optional<PublishDraftRecord> findById(long id) {
        return jdbc.query("SELECT * FROM publish_draft WHERE id=:id",
                Map.of("id", id), this::mapRow).stream().findFirst();
    }

    // 修复点：新增 userId+id 联合查询方法，防止越权访问
    public Optional<PublishDraftRecord> findByIdAndUserId(long id, long userId) {
        return jdbc.query("SELECT * FROM publish_draft WHERE id=:id AND user_id=:userId",
                Map.of("id", id, "userId", userId), this::mapRow).stream().findFirst();
    }

    public Optional<PublishDraftRecord> findByUniqueKey(long userId, String uniqueKey) {
        return jdbc.query("""
                SELECT * FROM publish_draft WHERE user_id=:userId AND unique_key=:uniqueKey
                """, Map.of("userId", userId, "uniqueKey", uniqueKey), this::mapRow).stream().findFirst();
    }

    public List<PublishDraftRecord> findByUserId(long userId) {
        return jdbc.query("""
                SELECT * FROM publish_draft WHERE user_id=:userId ORDER BY created_at DESC
                """, Map.of("userId", userId), this::mapRow);
    }

    /** 查询最近一篇由单篇测试流程创建的草稿，供确认消息省略 draftId 时使用。 */
    public Optional<PublishDraftRecord> findLatestSingleTestByUserId(long userId) {
        return jdbc.query("""
                SELECT d.* FROM publish_draft d
                JOIN daily_content_plan c ON d.daily_content_plan_id = c.id
                JOIN weekly_plan w ON c.weekly_plan_id = w.id
                WHERE d.user_id=:userId AND w.user_id=:userId
                  AND w.unique_key LIKE 'single_test_note_%'
                ORDER BY d.created_at DESC LIMIT 1
                """, Map.of("userId", userId), this::mapRow).stream().findFirst();
    }

    public List<PublishDraftRecord> findByStatus(long userId, String status) {
        return jdbc.query("""
                SELECT * FROM publish_draft WHERE user_id=:userId AND status=:status ORDER BY created_at DESC
                """, Map.of("userId", userId, "status", status), this::mapRow);
    }

    public int updateContent(long id, String title, String body, String topicTagsJson, String coverCopy) {
        return jdbc.update("""
                UPDATE publish_draft SET title=:title, body=:body, topic_tags_json=:topicTagsJson,
                    cover_copy=:coverCopy, updated_at=CURRENT_TIMESTAMP
                WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("title", title)
                .addValue("body", body)
                .addValue("topicTagsJson", topicTagsJson)
                .addValue("coverCopy", coverCopy));
    }

    public int updateStatus(long id, String status) {
        return jdbc.update("""
                UPDATE publish_draft SET status=:status, updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, Map.of("id", id, "status", status));
    }

    public int updateStatusWithPrior(long id, String status, String priorStatus) {
        return jdbc.update("""
                UPDATE publish_draft SET status=:status, updated_at=CURRENT_TIMESTAMP
                WHERE id=:id AND status=:priorStatus
                """, Map.of("id", id, "status", status, "priorStatus", priorStatus));
    }

    public int updateRiskWarnings(long id, String riskWarnings) {
        return jdbc.update("""
                UPDATE publish_draft SET risk_warnings=:riskWarnings, updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, Map.of("id", id, "riskWarnings", riskWarnings));
    }

    public int updatePublished(long id, String status, String publishedUrl, String publishedAt) {
        return jdbc.update("""
                UPDATE publish_draft SET status=:status, published_url=:publishedUrl,
                    published_at=:publishedAt, updated_at=CURRENT_TIMESTAMP
                WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("status", status)
                .addValue("publishedUrl", publishedUrl)
                .addValue("publishedAt", publishedAt));
    }

    public int updateValidationResult(long id, String status, String validationResult) {
        return jdbc.update("""
                UPDATE publish_draft SET status=:status, validation_result=:validationResult,
                    updated_at=CURRENT_TIMESTAMP
                WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("status", status)
                .addValue("validationResult", validationResult));
    }

    private MapSqlParameterSource params(long userId, Long dailyContentPlanId, String title,
            String body, String topicTagsJson, String coverCopy, String uniqueKey) {
        return new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("dailyContentPlanId", dailyContentPlanId)
                .addValue("title", title)
                .addValue("body", body)
                .addValue("topicTagsJson", topicTagsJson)
                .addValue("coverCopy", coverCopy)
                .addValue("uniqueKey", uniqueKey);
    }

    private PublishDraftRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new PublishDraftRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                getLongOrNull(rs, "daily_content_plan_id"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getString("topic_tags_json"),
                rs.getString("cover_copy"),
                rs.getString("status"),
                rs.getString("platform_type"),
                rs.getString("unique_key"),
                rs.getString("source"),
                rs.getString("risk_warnings"),
                rs.getString("validation_result"),
                rs.getString("published_url"),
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
