package com.example.ilinkbot.db.repository.skill;

import com.example.ilinkbot.db.model.skill.SkillIdempotencyRecord;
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
public class SkillIdempotencyRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    /** INSERT OR IGNORE：重复键返回 false，由调用方复用既有记录。 */
    public boolean insertIfAbsent(SkillIdempotencyRecord record) {
        int inserted = jdbcTemplate.update("""
                INSERT OR IGNORE INTO skill_idempotency_record
                    (idempotency_key, user_id, skill_code, action_code, request_fingerprint,
                     status, result_reference, created_at, completed_at)
                VALUES
                    (:idempotencyKey, :userId, :skillCode, :actionCode, :requestFingerprint,
                     :status, :resultReference, :createdAt, :completedAt)
                """, params(record));
        return inserted == 1;
    }

    public Optional<SkillIdempotencyRecord> findByIdempotencyKey(String idempotencyKey) {
        List<SkillIdempotencyRecord> rows = jdbcTemplate.query("""
                SELECT * FROM skill_idempotency_record WHERE idempotency_key = :idempotencyKey
                """, new MapSqlParameterSource("idempotencyKey", idempotencyKey),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public void complete(String idempotencyKey, String resultReference, Instant now) {
        jdbcTemplate.update("""
                UPDATE skill_idempotency_record
                SET status = 'COMPLETED', result_reference = :resultReference, completed_at = :completedAt
                WHERE idempotency_key = :idempotencyKey
                """, new MapSqlParameterSource("idempotencyKey", idempotencyKey)
                .addValue("resultReference", resultReference == null ? "" : resultReference)
                .addValue("completedAt", now.toString()));
    }

    /** 失败后删除记录，允许后续重试重新抢占。 */
    public void delete(String idempotencyKey) {
        jdbcTemplate.update("""
                DELETE FROM skill_idempotency_record WHERE idempotency_key = :idempotencyKey
                """, new MapSqlParameterSource("idempotencyKey", idempotencyKey));
    }

    /** 超时接管：仅当记录仍为 IN_PROGRESS 且超过 cutoff 时更新，保证并发下只有一个接管者。 */
    public boolean reclaimStaleIfNeeded(String idempotencyKey, Instant cutoff, Instant now) {
        int updated = jdbcTemplate.update("""
                UPDATE skill_idempotency_record
                SET created_at = :now, result_reference = ''
                WHERE idempotency_key = :idempotencyKey AND status = 'IN_PROGRESS' AND created_at <= :cutoff
                """, new MapSqlParameterSource("idempotencyKey", idempotencyKey)
                .addValue("cutoff", cutoff.toString())
                .addValue("now", now.toString()));
        return updated == 1;
    }

    private MapSqlParameterSource params(SkillIdempotencyRecord record) {
        return new MapSqlParameterSource()
                .addValue("idempotencyKey", record.idempotencyKey())
                .addValue("userId", record.userId())
                .addValue("skillCode", record.skillCode())
                .addValue("actionCode", record.actionCode())
                .addValue("requestFingerprint", record.requestFingerprint())
                .addValue("status", record.status())
                .addValue("resultReference", record.resultReference() == null ? "" : record.resultReference())
                .addValue("createdAt", record.createdAt().toString())
                .addValue("completedAt", record.completedAt() == null ? null : record.completedAt().toString());
    }

    private SkillIdempotencyRecord mapRow(ResultSet rs) throws SQLException {
        return new SkillIdempotencyRecord(
                rs.getString("idempotency_key"),
                rs.getLong("user_id"),
                rs.getString("skill_code"),
                rs.getString("action_code"),
                rs.getString("request_fingerprint"),
                rs.getString("status"),
                rs.getString("result_reference"),
                Instant.parse(rs.getString("created_at")),
                instant(rs.getString("completed_at"))
        );
    }

    private Instant instant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
