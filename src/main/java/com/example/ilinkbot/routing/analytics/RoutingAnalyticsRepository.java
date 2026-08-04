package com.example.ilinkbot.routing.analytics;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 从 skill_execution_audit 聚合路由指标。 */
@Repository
@RequiredArgsConstructor
public class RoutingAnalyticsRepository {

    private static final String ROUTING_STAGE = "route_stage = 'ROUTING'";

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public long countRoutingRows(RoutingMetricsQuery query, String extraCondition) {
        MapSqlParameterSource params = baseParams(query);
        String sql = "SELECT count(*) FROM skill_execution_audit WHERE " + ROUTING_STAGE;
        if (extraCondition != null && !extraCondition.isBlank()) {
            sql += " AND " + extraCondition;
        }
        sql += filterSql(query);
        Long count = jdbcTemplate.queryForObject(sql, params, Long.class);
        return count == null ? 0 : count;
    }

    public Map<String, Long> groupBy(RoutingMetricsQuery query, String column) {
        MapSqlParameterSource params = baseParams(query);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT " + column + " AS k, count(*) AS c FROM skill_execution_audit"
                        + " WHERE " + ROUTING_STAGE + " AND " + column + " IS NOT NULL AND " + column + " <> ''"
                        + filterSql(query) + " GROUP BY " + column,
                params);
        java.util.Map<String, Long> result = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            result.put(String.valueOf(row.get("k")), ((Number) row.get("c")).longValue());
        }
        return result;
    }

    public Map<String, Long> groupErrorCodes(RoutingMetricsQuery query) {
        MapSqlParameterSource params = baseParams(query);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT error_code AS k, count(*) AS c FROM skill_execution_audit"
                        + " WHERE error_code IS NOT NULL AND error_code <> ''" + filterSql(query)
                        + " GROUP BY error_code",
                params);
        java.util.Map<String, Long> result = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            result.put(String.valueOf(row.get("k")), ((Number) row.get("c")).longValue());
        }
        return result;
    }

    public List<Long> totalLatencies(RoutingMetricsQuery query) {
        return jdbcTemplate.queryForList(
                "SELECT total_latency_ms FROM skill_execution_audit WHERE " + ROUTING_STAGE + filterSql(query),
                baseParams(query), Long.class);
    }

    public List<Long> modelLatencies(RoutingMetricsQuery query) {
        return jdbcTemplate.queryForList(
                "SELECT model_latency_ms FROM skill_execution_audit WHERE " + ROUTING_STAGE
                        + " AND model_latency_ms IS NOT NULL" + filterSql(query),
                baseParams(query), Long.class);
    }

    public List<RoutingFailureSample> failureSamples(RoutingMetricsQuery query, int limit) {
        MapSqlParameterSource params = baseParams(query);
        params.addValue("limit", limit);
        return jdbcTemplate.query(
                "SELECT trace_id, user_id, skill_code, action_code, error_code, error_message,"
                        + " relation, fallback_target, started_at FROM skill_execution_audit"
                        + " WHERE error_code IS NOT NULL AND error_code <> ''" + filterSql(query)
                        + " ORDER BY started_at DESC LIMIT :limit",
                params,
                (rs, rowNum) -> new RoutingFailureSample(
                        rs.getString("trace_id"),
                        rs.getLong("user_id"),
                        rs.getString("skill_code"),
                        rs.getString("action_code"),
                        rs.getString("error_code"),
                        rs.getString("error_message"),
                        rs.getString("relation"),
                        rs.getString("fallback_target"),
                        parseInstant(rs.getString("started_at"))));
    }

    private String filterSql(RoutingMetricsQuery query) {
        StringBuilder sql = new StringBuilder();
        if (query.userId() != null) {
            sql.append(" AND user_id = :userId");
        }
        if (query.from() != null) {
            sql.append(" AND started_at >= :fromTs");
        }
        if (query.to() != null) {
            sql.append(" AND started_at <= :toTs");
        }
        return sql.toString();
    }

    private MapSqlParameterSource baseParams(RoutingMetricsQuery query) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (query.userId() != null) {
            params.addValue("userId", query.userId());
        }
        if (query.from() != null) {
            params.addValue("fromTs", query.from().toString());
        }
        if (query.to() != null) {
            params.addValue("toTs", query.to().toString());
        }
        return params;
    }

    private Instant parseInstant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value);
    }
}
