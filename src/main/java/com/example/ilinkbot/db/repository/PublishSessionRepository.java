package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.enums.PublishSessionStatus;
import com.example.ilinkbot.db.model.PublishSessionRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PublishSessionRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public PublishSessionRecord insert(PublishSessionRecord record) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", record.id())
                .addValue("userId", record.userId())
                .addValue("draftId", record.draftId())
                .addValue("draftVersion", record.draftVersion())
                .addValue("title", record.title())
                .addValue("content", record.content())
                .addValue("topicsJson", record.topicsJson())
                .addValue("mediaUrlsJson", record.mediaUrlsJson())
                .addValue("tokenHash", record.tokenHash())
                .addValue("status", record.status().name())
                .addValue("expiresAt", record.expiresAt().toString());
        return jdbcTemplate.queryForObject("""
                INSERT INTO publish_session (
                    id, user_id, draft_id, draft_version, title, content, topics_json, media_urls_json,
                    token_hash, status, expires_at, updated_at
                ) VALUES (
                    :id, :userId, :draftId, :draftVersion, :title, :content, :topicsJson, :mediaUrlsJson,
                    :tokenHash, :status, :expiresAt, CURRENT_TIMESTAMP
                )
                RETURNING *
                """, params, this::mapRow);
    }

    public Optional<PublishSessionRecord> findByTokenHash(String tokenHash) {
        List<PublishSessionRecord> rows = jdbcTemplate.query(
                "SELECT * FROM publish_session WHERE token_hash = :tokenHash",
                Map.of("tokenHash", tokenHash), this::mapRow);
        return rows.stream().findFirst();
    }

    /** Closes a previous attempt before a fresh opaque token is issued for the same draft version. */
    public int closeOpenByUserAndDraftVersion(long userId, String draftId, int draftVersion, OffsetDateTime now) {
        return jdbcTemplate.update("""
                UPDATE publish_session
                SET status = 'EXPIRED', updated_at = :now
                WHERE user_id = :userId
                  AND draft_id = :draftId
                  AND draft_version = :draftVersion
                  AND status IN ('CREATED', 'FILLING', 'WAITING_USER_PUBLISH')
                """, Map.of(
                "userId", userId,
                "draftId", draftId,
                "draftVersion", draftVersion,
                "now", now.toString()));
    }

    public boolean markStarted(String id, OffsetDateTime now) {
        return jdbcTemplate.update("""
                UPDATE publish_session
                SET status = 'FILLING', started_at = :now, updated_at = :now
                WHERE id = :id AND status IN ('CREATED', 'FILLING') AND expires_at > :now
                """, Map.of("id", id, "now", now.toString())) == 1;
    }

    public boolean markConfirmed(String id, String postUrl, OffsetDateTime now) {
        return jdbcTemplate.update("""
                UPDATE publish_session
                SET status = 'CONFIRMED', post_url = :postUrl, confirmed_at = :now, updated_at = :now
                WHERE id = :id AND status IN ('FILLING', 'WAITING_USER_PUBLISH') AND expires_at > :now
                """, Map.of("id", id, "postUrl", postUrl, "now", now.toString())) == 1;
    }

    public boolean markFailed(String id, String code, String message, OffsetDateTime now) {
        return jdbcTemplate.update("""
                UPDATE publish_session
                SET status = 'FAILED', failure_code = :code, failure_message = :message, updated_at = :now
                WHERE id = :id AND status IN ('CREATED', 'FILLING', 'WAITING_USER_PUBLISH')
                """, Map.of("id", id, "code", code, "message", message, "now", now.toString())) == 1;
    }

    public int expireOpenSessions(OffsetDateTime now) {
        return jdbcTemplate.update("""
                UPDATE publish_session
                SET status = 'EXPIRED', updated_at = :now
                WHERE status IN ('CREATED', 'FILLING', 'WAITING_USER_PUBLISH') AND expires_at <= :now
                """, Map.of("now", now.toString()));
    }

    private PublishSessionRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new PublishSessionRecord(
                rs.getString("id"), rs.getLong("user_id"), rs.getString("draft_id"),
                rs.getInt("draft_version"), rs.getString("title"), rs.getString("content"),
                rs.getString("topics_json"), rs.getString("media_urls_json"), rs.getString("token_hash"),
                PublishSessionStatus.valueOf(rs.getString("status")), DbTime.getOffsetDateTime(rs, "expires_at"),
                DbTime.getOffsetDateTime(rs, "started_at"), DbTime.getOffsetDateTime(rs, "confirmed_at"),
                rs.getString("post_url"), rs.getString("failure_code"), rs.getString("failure_message"),
                DbTime.getOffsetDateTime(rs, "created_at"), DbTime.getOffsetDateTime(rs, "updated_at"));
    }
}
