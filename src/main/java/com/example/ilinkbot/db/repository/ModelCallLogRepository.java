package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.enums.ModelCallStatus;
import com.example.ilinkbot.db.enums.ModelCapability;
import com.example.ilinkbot.db.enums.ModelProvider;
import com.example.ilinkbot.db.model.ModelCallLogRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ModelCallLogRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ModelCallLogRecord insertStarted(
            Long userId,
            Long messageId,
            ModelProvider provider,
            ModelCapability capability,
            String modelName
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("messageId", messageId)
                .addValue("provider", provider.name())
                .addValue("capability", capability.name())
                .addValue("modelName", modelName);

        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO model_call_log (
                            user_id,
                            message_id,
                            provider,
                            capability,
                            model_name,
                            status
                        )
                        VALUES (
                            :userId,
                            :messageId,
                            :provider,
                            :capability,
                            :modelName,
                            'STARTED'
                        )
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public ModelCallLogRecord markSucceeded(
            long id,
            String requestId,
            long latencyMs,
            Integer promptTokens,
            Integer completionTokens
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("requestId", requestId)
                .addValue("latencyMs", latencyMs)
                .addValue("promptTokens", promptTokens)
                .addValue("completionTokens", completionTokens);

        return jdbcTemplate.queryForObject(
                """
                        UPDATE model_call_log
                        SET status = 'SUCCEEDED',
                            request_id = :requestId,
                            latency_ms = :latencyMs,
                            prompt_tokens = :promptTokens,
                            completion_tokens = :completionTokens,
                            finished_at = CURRENT_TIMESTAMP
                        WHERE id = :id
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public ModelCallLogRecord markFailed(long id, String errorCode, String errorMessage, long latencyMs) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("errorCode", errorCode)
                .addValue("errorMessage", errorMessage)
                .addValue("latencyMs", latencyMs);

        return jdbcTemplate.queryForObject(
                """
                        UPDATE model_call_log
                        SET status = 'FAILED',
                            error_code = :errorCode,
                            error_message = :errorMessage,
                            latency_ms = :latencyMs,
                            finished_at = CURRENT_TIMESTAMP
                        WHERE id = :id
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public Optional<ModelCallLogRecord> findById(long id) {
        List<ModelCallLogRecord> records = jdbcTemplate.query(
                """
                        SELECT *
                        FROM model_call_log
                        WHERE id = :id
                        """,
                Map.of("id", id),
                this::mapRow
        );
        return records.stream().findFirst();
    }

    private ModelCallLogRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ModelCallLogRecord(
                rs.getLong("id"),
                nullableLong(rs, "user_id"),
                nullableLong(rs, "message_id"),
                ModelProvider.valueOf(rs.getString("provider")),
                ModelCapability.valueOf(rs.getString("capability")),
                rs.getString("model_name"),
                ModelCallStatus.valueOf(rs.getString("status")),
                rs.getString("request_id"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                nullableLong(rs, "latency_ms"),
                nullableInt(rs, "prompt_tokens"),
                nullableInt(rs, "completion_tokens"),
                DbTime.getOffsetDateTime(rs, "started_at"),
                DbTime.getOffsetDateTime(rs, "finished_at")
        );
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
