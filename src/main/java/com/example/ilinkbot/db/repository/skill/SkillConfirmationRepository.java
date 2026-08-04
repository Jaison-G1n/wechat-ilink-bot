package com.example.ilinkbot.db.repository.skill;

import com.example.ilinkbot.db.model.skill.SkillConfirmationRecord;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class SkillConfirmationRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public void insert(SkillConfirmationRecord record) {
        jdbcTemplate.update("""
                INSERT INTO skill_confirmation
                    (confirmation_id, session_id, user_id, skill_code, action_code, preview_hash,
                     data_version, topic_version, token_hash, status, expires_at, consumed_at, created_at)
                VALUES
                    (:confirmationId, :sessionId, :userId, :skillCode, :actionCode, :previewHash,
                     :dataVersion, :topicVersion, :tokenHash, :status, :expiresAt, :consumedAt, :createdAt)
                """, params(record));
    }

    public Optional<SkillConfirmationRecord> findById(String confirmationId) {
        List<SkillConfirmationRecord> rows = jdbcTemplate.query("""
                SELECT * FROM skill_confirmation WHERE confirmation_id = :confirmationId
                """, new MapSqlParameterSource("confirmationId", confirmationId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public Optional<SkillConfirmationRecord> findPendingBySession(String sessionId) {
        List<SkillConfirmationRecord> rows = jdbcTemplate.query("""
                SELECT * FROM skill_confirmation
                WHERE session_id = :sessionId AND status = 'PENDING'
                ORDER BY created_at DESC LIMIT 1
                """, new MapSqlParameterSource("sessionId", sessionId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    /** 条件消费：单次成功（并发下只有一个线程能消费成功）。 */
    public boolean consumeIfPending(String confirmationId, Instant now) {
        int updated = jdbcTemplate.update("""
                UPDATE skill_confirmation
                SET status = 'CONSUMED', consumed_at = :consumedAt
                WHERE confirmation_id = :confirmationId AND status = 'PENDING' AND expires_at > :now
                """, new MapSqlParameterSource("confirmationId", confirmationId)
                .addValue("consumedAt", now.toString())
                .addValue("now", now.toString()));
        return updated == 1;
    }

    public void expirePending(Instant now) {
        jdbcTemplate.update("""
                UPDATE skill_confirmation
                SET status = 'EXPIRED'
                WHERE status = 'PENDING' AND expires_at <= :now
                """, new MapSqlParameterSource("now", now.toString()));
    }

    public void invalidateBySession(String sessionId) {
        jdbcTemplate.update("""
                UPDATE skill_confirmation
                SET status = 'INVALIDATED'
                WHERE session_id = :sessionId AND status = 'PENDING'
                """, new MapSqlParameterSource("sessionId", sessionId));
    }

    private MapSqlParameterSource params(SkillConfirmationRecord record) {
        return new MapSqlParameterSource()
                .addValue("confirmationId", record.confirmationId())
                .addValue("sessionId", record.sessionId())
                .addValue("userId", record.userId())
                .addValue("skillCode", record.skillCode())
                .addValue("actionCode", record.actionCode())
                .addValue("previewHash", record.previewHash())
                .addValue("dataVersion", record.dataVersion())
                .addValue("topicVersion", record.topicVersion())
                .addValue("tokenHash", record.tokenHash())
                .addValue("status", record.status().name())
                .addValue("expiresAt", record.expiresAt().toString())
                .addValue("consumedAt", record.consumedAt() == null ? null : record.consumedAt().toString())
                .addValue("createdAt", record.createdAt().toString());
    }

    private SkillConfirmationRecord mapRow(ResultSet rs) throws SQLException {
        return new SkillConfirmationRecord(
                rs.getString("confirmation_id"),
                rs.getString("session_id"),
                rs.getLong("user_id"),
                rs.getString("skill_code"),
                rs.getString("action_code"),
                rs.getString("preview_hash"),
                rs.getInt("data_version"),
                rs.getInt("topic_version"),
                rs.getString("token_hash"),
                ConfirmationStatus.valueOf(rs.getString("status")),
                Instant.parse(rs.getString("expires_at")),
                instant(rs.getString("consumed_at")),
                Instant.parse(rs.getString("created_at"))
        );
    }

    private Instant instant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
