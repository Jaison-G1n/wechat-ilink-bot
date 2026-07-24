package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.WorkoutPlanRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WorkoutPlanRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public WorkoutPlanRecord insert(long userId, double targetCalories, Double estimatedCalories,
                                    String planDate, String status) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("targetCalories", targetCalories)
                .addValue("estimatedCalories", estimatedCalories)
                .addValue("planDate", planDate)
                .addValue("status", status);

        return jdbcTemplate.queryForObject(
                """
                INSERT INTO workout_plan
                    (user_id, total_target_calories, total_estimated_calories, plan_date, status)
                VALUES (:userId, :targetCalories, :estimatedCalories, :planDate, :status)
                RETURNING *
                """,
                params,
                this::mapRow
        );
    }

    public Optional<WorkoutPlanRecord> findById(long id) {
        List<WorkoutPlanRecord> records = jdbcTemplate.query(
                "SELECT * FROM workout_plan WHERE id = :id",
                new MapSqlParameterSource("id", id),
                this::mapRow
        );
        return records.stream().findFirst();
    }

    public Optional<WorkoutPlanRecord> findLatestByUserIdAndDate(long userId, String planDate) {
        List<WorkoutPlanRecord> records = jdbcTemplate.query(
                """
                SELECT * FROM workout_plan
                WHERE user_id = :userId AND plan_date = :planDate
                ORDER BY id DESC LIMIT 1
                """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("planDate", planDate),
                this::mapRow
        );
        return records.stream().findFirst();
    }

    private WorkoutPlanRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WorkoutPlanRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getDouble("total_target_calories"),
                nullableDouble(rs, "total_estimated_calories"),
                rs.getString("plan_date"),
                rs.getString("status"),
                rs.getString("note"),
                DbTime.getOffsetDateTime(rs, "created_at"),
                DbTime.getOffsetDateTime(rs, "updated_at")
        );
    }

    private Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
