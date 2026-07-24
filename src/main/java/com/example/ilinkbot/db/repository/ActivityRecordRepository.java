package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.ActivityRecordRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ActivityRecordRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ActivityRecordRecord insert(ActivityRecordRecord record) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", record.userId())
                .addValue("planItemId", record.planItemId())
                .addValue("exerciseType", record.exerciseType())
                .addValue("exerciseName", record.exerciseName())
                .addValue("durationMinutes", record.durationMinutes())
                .addValue("distanceKm", record.distanceKm())
                .addValue("intensity", record.intensity())
                .addValue("actualCalories", record.actualCalories())
                .addValue("exerciseTime", record.exerciseTime())
                .addValue("note", record.note());

        return jdbcTemplate.queryForObject(
                """
                INSERT INTO activity_record (user_id, plan_item_id, exercise_type, exercise_name,
                    duration_minutes, distance_km, intensity, actual_calories, exercise_time, note)
                VALUES (:userId, :planItemId, :exerciseType, :exerciseName,
                    :durationMinutes, :distanceKm, :intensity, :actualCalories, :exerciseTime, :note)
                RETURNING *
                """,
                params,
                this::mapRow
        );
    }

    public List<ActivityRecordRecord> findByUserIdAndDate(long userId, LocalDate date) {
        return jdbcTemplate.query(
                """
                SELECT * FROM activity_record
                WHERE user_id = :userId AND substr(exercise_time, 1, 10) = :dateStr
                ORDER BY exercise_time DESC
                """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("dateStr", date.toString()),
                this::mapRow
        );
    }

    public double sumCaloriesByUserIdAndDate(long userId, LocalDate date) {
        Double result = jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(actual_calories), 0) FROM activity_record
                WHERE user_id = :userId AND substr(exercise_time, 1, 10) = :dateStr
                """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("dateStr", date.toString()),
                Double.class
        );
        return result != null ? result : 0.0;
    }

    private ActivityRecordRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ActivityRecordRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                nullableLong(rs, "plan_item_id"),
                rs.getString("exercise_type"),
                rs.getString("exercise_name"),
                rs.getInt("duration_minutes"),
                nullableDouble(rs, "distance_km"),
                rs.getString("intensity"),
                rs.getDouble("actual_calories"),
                rs.getString("exercise_time"),
                rs.getString("note"),
                DbTime.getOffsetDateTime(rs, "created_at")
        );
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
