package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.WorkoutPlanItemRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WorkoutPlanItemRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public List<WorkoutPlanItemRecord> batchInsert(long planId, List<WorkoutPlanItemRecord> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource[] batchParams = items.stream()
                .map(item -> new MapSqlParameterSource()
                        .addValue("planId", planId)
                        .addValue("exerciseType", item.exerciseType())
                        .addValue("exerciseName", item.exerciseName())
                        .addValue("durationMinutes", item.durationMinutes())
                        .addValue("intensity", item.intensity())
                        .addValue("sets", item.sets())
                        .addValue("repetitions", item.repetitions())
                        .addValue("estimatedCalories", item.estimatedCalories())
                        .addValue("sortOrder", item.sortOrder()))
                .toArray(MapSqlParameterSource[]::new);

        jdbcTemplate.batchUpdate(
                """
                INSERT INTO workout_plan_item (plan_id, exercise_type, exercise_name, duration_minutes, intensity,
                    sets, repetitions, estimated_calories, sort_order)
                VALUES (:planId, :exerciseType, :exerciseName, :durationMinutes, :intensity,
                    :sets, :repetitions, :estimatedCalories, :sortOrder)
                """,
                batchParams
        );
        return findByPlanId(planId);
    }

    public List<WorkoutPlanItemRecord> findByPlanId(long planId) {
        return jdbcTemplate.query(
                """
                SELECT * FROM workout_plan_item WHERE plan_id = :planId ORDER BY sort_order
                """,
                new MapSqlParameterSource("planId", planId),
                this::mapRow
        );
    }

    private WorkoutPlanItemRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WorkoutPlanItemRecord(
                rs.getLong("id"),
                rs.getLong("plan_id"),
                rs.getString("exercise_type"),
                rs.getString("exercise_name"),
                rs.getInt("duration_minutes"),
                rs.getString("intensity"),
                nullableInt(rs, "sets"),
                nullableInt(rs, "repetitions"),
                rs.getDouble("estimated_calories"),
                rs.getInt("sort_order"),
                DbTime.getOffsetDateTime(rs, "created_at")
        );
    }

    private Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
