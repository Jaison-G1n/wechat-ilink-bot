package com.example.ilinkbot.db.repository.memory;

import com.example.ilinkbot.model.memory.UserMemory;
import com.example.ilinkbot.model.memory.UserMemoryScope;
import com.example.ilinkbot.model.memory.UserMemorySource;
import com.example.ilinkbot.model.memory.UserMemoryStatus;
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
public class UserMemoryRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public UserMemory insert(UserMemory memory) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO user_memory
                    (user_id, scope, memory_key, value, normalized_value, source, confidence,
                     confirmed_by_user, status, expires_at, created_at, updated_at, version)
                VALUES
                    (:userId, :scope, :memoryKey, :value, :normalizedValue, :source, :confidence,
                     :confirmedByUser, :status, :expiresAt, :createdAt, :updatedAt, 1)
                RETURNING *
                """, params(memory), (rs, rowNum) -> mapRow(rs));
    }

    public List<UserMemory> findActiveByUser(long userId, int limit) {
        return jdbcTemplate.query("""
                SELECT * FROM user_memory
                WHERE user_id = :userId AND status = 'ACTIVE'
                  AND (expires_at IS NULL OR expires_at > :now)
                ORDER BY updated_at DESC LIMIT :limit
                """, new MapSqlParameterSource("userId", userId)
                .addValue("now", Instant.now().toString())
                .addValue("limit", limit),
                (rs, rowNum) -> mapRow(rs));
    }

    public Optional<UserMemory> findActiveByKey(long userId, UserMemoryScope scope, String memoryKey) {
        List<UserMemory> rows = jdbcTemplate.query("""
                SELECT * FROM user_memory
                WHERE user_id = :userId AND scope = :scope AND memory_key = :memoryKey AND status = 'ACTIVE'
                ORDER BY version DESC LIMIT 1
                """, new MapSqlParameterSource("userId", userId)
                .addValue("scope", scope.name())
                .addValue("memoryKey", memoryKey),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    /** 同一 key 仅保留一个 ACTIVE 版本：旧版本失效。 */
    public void invalidateActive(long userId, UserMemoryScope scope, String memoryKey) {
        jdbcTemplate.update("""
                UPDATE user_memory
                SET status = 'INACTIVE', updated_at = :now, version = version + 1
                WHERE user_id = :userId AND scope = :scope AND memory_key = :memoryKey AND status = 'ACTIVE'
                """, new MapSqlParameterSource("userId", userId)
                .addValue("scope", scope.name())
                .addValue("memoryKey", memoryKey)
                .addValue("now", Instant.now().toString()));
    }

    public void markDeleted(long userId, UserMemoryScope scope, String memoryKey) {
        jdbcTemplate.update("""
                UPDATE user_memory
                SET status = 'DELETED', updated_at = :now, version = version + 1
                WHERE user_id = :userId AND scope = :scope AND memory_key = :memoryKey AND status = 'ACTIVE'
                """, new MapSqlParameterSource("userId", userId)
                .addValue("scope", scope.name())
                .addValue("memoryKey", memoryKey)
                .addValue("now", Instant.now().toString()));
    }

    private MapSqlParameterSource params(UserMemory memory) {
        return new MapSqlParameterSource()
                .addValue("userId", memory.userId())
                .addValue("scope", memory.scope().name())
                .addValue("memoryKey", memory.memoryKey())
                .addValue("value", memory.value())
                .addValue("normalizedValue", memory.normalizedValue() == null ? "" : memory.normalizedValue())
                .addValue("source", memory.source().name())
                .addValue("confidence", memory.confidence())
                .addValue("confirmedByUser", memory.confirmedByUser() ? 1 : 0)
                .addValue("status", memory.status().name())
                .addValue("expiresAt", memory.expiresAt() == null ? null : memory.expiresAt().toString())
                .addValue("createdAt", memory.createdAt().toString())
                .addValue("updatedAt", memory.updatedAt().toString());
    }

    private UserMemory mapRow(ResultSet rs) throws SQLException {
        return new UserMemory(
                rs.getLong("memory_id"),
                rs.getLong("user_id"),
                UserMemoryScope.valueOf(rs.getString("scope")),
                rs.getString("memory_key"),
                rs.getString("value"),
                rs.getString("normalized_value"),
                UserMemorySource.valueOf(rs.getString("source")),
                rs.getInt("confidence"),
                rs.getInt("confirmed_by_user") == 1,
                UserMemoryStatus.valueOf(rs.getString("status")),
                parseInstant(rs.getString("expires_at")),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")),
                rs.getLong("version"));
    }

    private Instant parseInstant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
