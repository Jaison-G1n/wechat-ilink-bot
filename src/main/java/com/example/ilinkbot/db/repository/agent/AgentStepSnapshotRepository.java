package com.example.ilinkbot.db.repository.agent;

import com.example.ilinkbot.db.model.agent.AgentStepSnapshot;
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
public class AgentStepSnapshotRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public long insert(AgentStepSnapshot snapshot) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO agent_step_snapshot
                    (task_id, attempt_id, parent_attempt_id, step_index, user_id, conversation_id, trace_id,
                     tool_name, tool_version, method_signature, argument_fingerprint, redacted_arguments,
                     estimated_argument_tokens, status, cache_eligible, cache_hit, started_at, created_at, updated_at)
                VALUES
                    (:taskId, :attemptId, :parentAttemptId, :stepIndex, :userId, :conversationId, :traceId,
                     :toolName, :toolVersion, :methodSignature, :argumentFingerprint, :redactedArguments,
                     :estimatedArgumentTokens, :status, 0, 0, :startedAt, :createdAt, :updatedAt)
                RETURNING snapshot_id
                """, params(snapshot), Long.class);
    }

    public void updateToRunning(long snapshotId) {
        jdbcTemplate.update("""
                UPDATE agent_step_snapshot SET status = 'RUNNING', updated_at = :now
                WHERE snapshot_id = :snapshotId
                """, new MapSqlParameterSource("snapshotId", snapshotId).addValue("now", Instant.now().toString()));
    }

    public void complete(AgentStepSnapshot snapshot) {
        jdbcTemplate.update("""
                UPDATE agent_step_snapshot SET
                    status = :status,
                    result_json = :resultJson,
                    result_type = :resultType,
                    result_type_signature = :resultTypeSignature,
                    result_fingerprint = :resultFingerprint,
                    result_size_bytes = :resultSizeBytes,
                    estimated_result_tokens = :estimatedResultTokens,
                    cache_eligible = :cacheEligible,
                    cache_hit = :cacheHit,
                    source_snapshot_id = :sourceSnapshotId,
                    expires_at = :expiresAt,
                    completed_at = :completedAt,
                    duration_ms = :durationMs,
                    error_code = :errorCode,
                    redacted_error_message = :redactedErrorMessage,
                    updated_at = :updatedAt,
                    version = version + 1
                WHERE snapshot_id = :snapshotId
                """, params(snapshot));
    }

    public Optional<AgentStepSnapshot> findCacheCandidate(String toolName, String fingerprint,
            Long userId, Instant after, int limit) {
        List<AgentStepSnapshot> rows = jdbcTemplate.query("""
                SELECT * FROM agent_step_snapshot
                WHERE tool_name = :toolName AND argument_fingerprint = :fingerprint
                  AND user_id = :userId AND status = 'SUCCEEDED' AND cache_eligible = 1
                  AND (expires_at IS NULL OR expires_at >= :after)
                ORDER BY completed_at DESC LIMIT :limit
                """, new MapSqlParameterSource("toolName", toolName)
                .addValue("fingerprint", fingerprint)
                .addValue("userId", userId)
                .addValue("after", after.toString())
                .addValue("limit", limit),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public Optional<AgentStepSnapshot> findRunning(String toolName, String fingerprint, Long userId,
            Instant notBefore) {
        List<AgentStepSnapshot> rows = jdbcTemplate.query("""
                SELECT * FROM agent_step_snapshot
                WHERE tool_name = :toolName AND argument_fingerprint = :fingerprint
                  AND user_id = :userId AND status IN ('PENDING','RUNNING') AND started_at >= :notBefore
                ORDER BY started_at DESC LIMIT 1
                """, new MapSqlParameterSource("toolName", toolName)
                .addValue("fingerprint", fingerprint)
                .addValue("userId", userId)
                .addValue("notBefore", notBefore.toString()),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public int expireByTools(Long userId, List<String> toolNames) {
        if (toolNames == null || toolNames.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.update("""
                UPDATE agent_step_snapshot
                SET status = 'EXPIRED', updated_at = :now, version = version + 1
                WHERE user_id = :userId AND tool_name IN (:toolNames) AND status = 'SUCCEEDED' AND cache_eligible = 1
                """, new MapSqlParameterSource("userId", userId)
                .addValue("toolNames", toolNames)
                .addValue("now", Instant.now().toString()));
    }

    public List<AgentStepSnapshot> findRecent(Long userId, int limit) {
        return jdbcTemplate.query("""
                SELECT * FROM agent_step_snapshot
                WHERE user_id = :userId ORDER BY started_at DESC LIMIT :limit
                """, new MapSqlParameterSource("userId", userId).addValue("limit", limit),
                (rs, rowNum) -> mapRow(rs));
    }

    private MapSqlParameterSource params(AgentStepSnapshot snapshot) {
        return new MapSqlParameterSource()
                .addValue("snapshotId", snapshot.snapshotId())
                .addValue("taskId", snapshot.taskId())
                .addValue("attemptId", snapshot.attemptId())
                .addValue("parentAttemptId", snapshot.parentAttemptId())
                .addValue("stepIndex", snapshot.stepIndex())
                .addValue("userId", snapshot.userId())
                .addValue("conversationId", snapshot.conversationId() == null ? "" : snapshot.conversationId())
                .addValue("traceId", snapshot.traceId() == null ? "" : snapshot.traceId())
                .addValue("toolName", snapshot.toolName())
                .addValue("toolVersion", snapshot.toolVersion())
                .addValue("methodSignature", snapshot.methodSignature() == null ? "" : snapshot.methodSignature())
                .addValue("argumentFingerprint", snapshot.argumentFingerprint())
                .addValue("redactedArguments", snapshot.redactedArguments())
                .addValue("estimatedArgumentTokens", snapshot.estimatedArgumentTokens())
                .addValue("status", snapshot.status())
                .addValue("resultJson", snapshot.resultJson())
                .addValue("resultType", snapshot.resultType() == null ? "" : snapshot.resultType())
                .addValue("resultTypeSignature", snapshot.resultTypeSignature() == null ? "" : snapshot.resultTypeSignature())
                .addValue("resultFingerprint", snapshot.resultFingerprint())
                .addValue("resultSizeBytes", snapshot.resultSizeBytes())
                .addValue("estimatedResultTokens", snapshot.estimatedResultTokens())
                .addValue("cacheEligible", snapshot.cacheEligible() ? 1 : 0)
                .addValue("cacheHit", snapshot.cacheHit() ? 1 : 0)
                .addValue("sourceSnapshotId", snapshot.sourceSnapshotId())
                .addValue("expiresAt", snapshot.expiresAt() == null ? null : snapshot.expiresAt().toString())
                .addValue("startedAt", snapshot.startedAt().toString())
                .addValue("completedAt", snapshot.completedAt() == null ? null : snapshot.completedAt().toString())
                .addValue("durationMs", snapshot.durationMs())
                .addValue("errorCode", snapshot.errorCode())
                .addValue("redactedErrorMessage", snapshot.redactedErrorMessage() == null ? "" : snapshot.redactedErrorMessage())
                .addValue("createdAt", snapshot.createdAt().toString())
                .addValue("updatedAt", snapshot.updatedAt().toString());
    }

    private AgentStepSnapshot mapRow(ResultSet rs) throws SQLException {
        return new AgentStepSnapshot(
                rs.getLong("snapshot_id"),
                rs.getString("task_id"),
                rs.getString("attempt_id"),
                rs.getString("parent_attempt_id"),
                rs.getInt("step_index"),
                nullableLong(rs, "user_id"),
                rs.getString("conversation_id"),
                rs.getString("trace_id"),
                rs.getString("tool_name"),
                rs.getString("tool_version"),
                rs.getString("method_signature"),
                rs.getString("argument_fingerprint"),
                rs.getString("redacted_arguments"),
                nullableInt(rs, "estimated_argument_tokens"),
                rs.getString("status"),
                rs.getString("result_json"),
                rs.getString("result_type"),
                rs.getString("result_type_signature"),
                rs.getString("result_fingerprint"),
                nullableInt(rs, "result_size_bytes"),
                nullableInt(rs, "estimated_result_tokens"),
                rs.getInt("cache_eligible") == 1,
                rs.getInt("cache_hit") == 1,
                nullableLong(rs, "source_snapshot_id"),
                parseInstant(rs.getString("expires_at")),
                Instant.parse(rs.getString("started_at")),
                parseInstant(rs.getString("completed_at")),
                nullableLong(rs, "duration_ms"),
                rs.getString("error_code"),
                rs.getString("redacted_error_message"),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")),
                rs.getLong("version"));
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private Instant parseInstant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
