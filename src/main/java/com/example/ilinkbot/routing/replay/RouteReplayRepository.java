package com.example.ilinkbot.routing.replay;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class RouteReplayRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public void insert(RouteReplayCase replayCase) {
        jdbcTemplate.update("""
                INSERT INTO route_replay_case
                    (case_id, normalized_text, context_scenario, active_skill_code, active_action_code,
                     expected_input_schema, expected_relation, expected_skill_code, expected_action_code,
                     expected_fallback, expected_parameters, risk_level, enabled, source, notes,
                     created_at, updated_at)
                VALUES
                    (:caseId, :normalizedText, :contextScenario, :activeSkillCode, :activeActionCode,
                     :expectedInputSchema, :expectedRelation, :expectedSkillCode, :expectedActionCode,
                     :expectedFallback, :expectedParameters, :riskLevel, :enabled, :source, :notes,
                     :createdAt, :updatedAt)
                """, params(replayCase));
    }

    public List<RouteReplayCase> findEnabled() {
        return jdbcTemplate.query("""
                SELECT * FROM route_replay_case WHERE enabled = 1 ORDER BY case_id
                """, new MapSqlParameterSource(), (rs, rowNum) -> mapRow(rs));
    }

    public Optional<RouteReplayCase> findById(String caseId) {
        List<RouteReplayCase> rows = jdbcTemplate.query(
                "SELECT * FROM route_replay_case WHERE case_id = :caseId",
                new MapSqlParameterSource("caseId", caseId), (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    private MapSqlParameterSource params(RouteReplayCase replayCase) {
        Instant now = Instant.now();
        return new MapSqlParameterSource()
                .addValue("caseId", replayCase.caseId())
                .addValue("normalizedText", replayCase.normalizedText())
                .addValue("contextScenario", nullToEmpty(replayCase.contextScenario()))
                .addValue("activeSkillCode", replayCase.activeSkillCode())
                .addValue("activeActionCode", replayCase.activeActionCode())
                .addValue("expectedInputSchema", toJson(replayCase.expectedInputSchema()))
                .addValue("expectedRelation", replayCase.expectedRelation())
                .addValue("expectedSkillCode", replayCase.expectedSkillCode())
                .addValue("expectedActionCode", replayCase.expectedActionCode())
                .addValue("expectedFallback", replayCase.expectedFallback())
                .addValue("expectedParameters", toJson(replayCase.expectedParameters()))
                .addValue("riskLevel", replayCase.riskLevel())
                .addValue("enabled", replayCase.enabled() ? 1 : 0)
                .addValue("source", nullToEmpty(replayCase.source()))
                .addValue("notes", nullToEmpty(replayCase.notes()))
                .addValue("createdAt", (replayCase.createdAt() == null ? now : replayCase.createdAt()).toString())
                .addValue("updatedAt", (replayCase.updatedAt() == null ? now : replayCase.updatedAt()).toString());
    }

    private RouteReplayCase mapRow(ResultSet rs) throws SQLException {
        return new RouteReplayCase(
                rs.getString("case_id"),
                rs.getString("normalized_text"),
                rs.getString("context_scenario"),
                rs.getString("active_skill_code"),
                rs.getString("active_action_code"),
                fromJsonList(rs.getString("expected_input_schema"),
                        com.example.ilinkbot.routing.ExpectedInputSchema.class),
                rs.getString("expected_relation"),
                rs.getString("expected_skill_code"),
                rs.getString("expected_action_code"),
                rs.getString("expected_fallback"),
                fromJsonMap(rs.getString("expected_parameters")),
                rs.getString("risk_level"),
                rs.getInt("enabled") == 1,
                rs.getString("source"),
                rs.getString("notes"),
                parseInstant(rs.getString("created_at")),
                parseInstant(rs.getString("updated_at")));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private Map<String, Object> fromJsonMap(String value) {
        if (!StringUtils.hasText(value)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(value, MAP_TYPE);
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private <T> List<T> fromJsonList(String value, Class<T> type) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(value,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, type));
        } catch (Exception exception) {
            return List.of();
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private Instant parseInstant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
