package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.EphemeralContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** ephemeral_context 表：每用户每类型一条，upsert 覆盖，条件 UPDATE 原子抢占。 */
@Repository
@RequiredArgsConstructor
public class EphemeralContextRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public EphemeralContext upsert(EphemeralContext context) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO ephemeral_context
                    (user_key, context_type, context_key, payload_json, summary, options_json,
                     status, selected_index, created_at, expires_at, updated_at)
                VALUES
                    (:userKey, :contextType, :contextKey, :payloadJson, :summary, :optionsJson,
                     :status, :selectedIndex, :createdAt, :expiresAt, :updatedAt)
                ON CONFLICT (user_key, context_type) DO UPDATE SET
                    context_key = :contextKey,
                    payload_json = :payloadJson,
                    summary = :summary,
                    options_json = :optionsJson,
                    status = :status,
                    selected_index = :selectedIndex,
                    expires_at = :expiresAt,
                    updated_at = :updatedAt
                RETURNING *
                """, params(context), (rs, rowNum) -> mapRow(rs));
    }

    public Optional<EphemeralContext> findByUserAndType(String userKey, String contextType) {
        List<EphemeralContext> rows = jdbcTemplate.query("""
                SELECT * FROM ephemeral_context
                WHERE user_key = :userKey AND context_type = :contextType
                ORDER BY id DESC
                LIMIT 1
                """, new MapSqlParameterSource("userKey", userKey).addValue("contextType", contextType),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    /** 原子抢占：仅当仍为 PENDING 且未过期时才把状态改为 CONSUMED/CANCELLED 等。 */
    public boolean claimPending(long id, String userKey, String newStatus, int selectedIndex,
            Instant now, Instant newExpiresAt) {
        int updated = jdbcTemplate.update("""
                UPDATE ephemeral_context
                SET status = :status, selected_index = :selectedIndex,
                    expires_at = :newExpiresAt, updated_at = :now
                WHERE id = :id AND user_key = :userKey
                  AND status = 'PENDING' AND expires_at > :now
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("userKey", userKey)
                .addValue("status", newStatus)
                .addValue("selectedIndex", selectedIndex)
                .addValue("newExpiresAt", newExpiresAt.toString())
                .addValue("now", now.toString()));
        return updated > 0;
    }

    /** 已过期提案的原子标记（不要求未过期），用于生成"已过期"提示且只生效一次。 */
    public boolean claimExpired(long id, String userKey, Instant now, Instant newExpiresAt) {
        int updated = jdbcTemplate.update("""
                UPDATE ephemeral_context
                SET status = 'EXPIRED', expires_at = :newExpiresAt, updated_at = :now
                WHERE id = :id AND user_key = :userKey AND status = 'PENDING'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("userKey", userKey)
                .addValue("newExpiresAt", newExpiresAt.toString())
                .addValue("now", now.toString()));
        return updated > 0;
    }

    public void delete(String userKey, String contextType) {
        jdbcTemplate.update("""
                DELETE FROM ephemeral_context
                WHERE user_key = :userKey AND context_type = :contextType
                """, new MapSqlParameterSource("userKey", userKey).addValue("contextType", contextType));
    }

    public int deleteExpired(Instant now) {
        return jdbcTemplate.update("""
                DELETE FROM ephemeral_context
                WHERE expires_at <= :now
                """, new MapSqlParameterSource("now", now.toString()));
    }

    private MapSqlParameterSource params(EphemeralContext context) {
        return new MapSqlParameterSource()
                .addValue("userKey", context.userKey())
                .addValue("contextType", context.contextType())
                .addValue("contextKey", context.contextKey())
                .addValue("payloadJson", context.payloadJson())
                .addValue("summary", context.summary())
                .addValue("optionsJson", context.optionsJson())
                .addValue("status", context.status())
                .addValue("selectedIndex", context.selectedIndex())
                .addValue("createdAt", context.createdAt().toString())
                .addValue("expiresAt", context.expiresAt().toString())
                .addValue("updatedAt", context.updatedAt().toString());
    }

    private EphemeralContext mapRow(ResultSet rs) throws SQLException {
        return new EphemeralContext(
                rs.getLong("id"),
                rs.getString("user_key"),
                rs.getString("context_type"),
                rs.getString("context_key"),
                rs.getString("payload_json"),
                rs.getString("summary"),
                rs.getString("options_json"),
                rs.getString("status"),
                rs.getInt("selected_index"),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("expires_at")),
                Instant.parse(rs.getString("updated_at"))
        );
    }
}
