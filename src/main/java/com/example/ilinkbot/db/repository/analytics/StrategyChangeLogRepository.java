package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.StrategyChangeLogRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class StrategyChangeLogRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public StrategyChangeLogRecord insert(long strategyId, String changeField,
            String beforeValue, String afterValue, String reason, String status) {
        return jdbc.queryForObject("""
                INSERT INTO strategy_change_log(strategy_id, change_field,
                    before_value, after_value, reason, status)
                VALUES (:strategyId, :changeField,
                    :beforeValue, :afterValue, :reason, :status)
                RETURNING *
                """, new MapSqlParameterSource()
                .addValue("strategyId", strategyId)
                .addValue("changeField", changeField)
                .addValue("beforeValue", beforeValue)
                .addValue("afterValue", afterValue)
                .addValue("reason", reason)
                .addValue("status", status),
                this::mapRow);
    }

    private StrategyChangeLogRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new StrategyChangeLogRecord(
                rs.getLong("id"),
                rs.getLong("strategy_id"),
                rs.getString("change_field"),
                rs.getString("before_value"),
                rs.getString("after_value"),
                rs.getString("reason"),
                rs.getString("status"),
                parseTimestamp(rs, "created_time"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
