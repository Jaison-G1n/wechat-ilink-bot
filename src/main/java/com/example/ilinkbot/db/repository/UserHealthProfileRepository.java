package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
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
public class UserHealthProfileRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public UserHealthProfileRecord upsert(UserHealthProfileRecord record) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", record.userId())
                .addValue("weightKg", record.weightKg())
                .addValue("heightCm", record.heightCm())
                .addValue("age", record.age())
                .addValue("gender", record.gender())
                .addValue("activityLevel", record.activityLevel())
                .addValue("goal", record.goal())
                .addValue("dietaryRestrictions", record.dietaryRestrictions());

        return jdbcTemplate.queryForObject(
                """
                INSERT INTO user_health_profile
                    (user_id, weight_kg, height_cm, age, gender, activity_level, goal, dietary_restrictions)
                VALUES
                    (:userId, :weightKg, :heightCm, :age, :gender, :activityLevel, :goal, :dietaryRestrictions)
                ON CONFLICT (user_id) DO UPDATE SET
                    weight_kg = :weightKg,
                    height_cm = :heightCm,
                    age = :age,
                    gender = :gender,
                    activity_level = :activityLevel,
                    goal = :goal,
                    dietary_restrictions = :dietaryRestrictions,
                    updated_at = CURRENT_TIMESTAMP
                RETURNING *
                """,
                params,
                this::mapRow
        );
    }

    public Optional<UserHealthProfileRecord> findByUserId(long userId) {
        List<UserHealthProfileRecord> records = jdbcTemplate.query(
                """
                SELECT * FROM user_health_profile WHERE user_id = :userId
                """,
                new MapSqlParameterSource("userId", userId),
                this::mapRow
        );
        return records.stream().findFirst();
    }

    private UserHealthProfileRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new UserHealthProfileRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                nullableDouble(rs, "weight_kg"),
                nullableDouble(rs, "height_cm"),
                nullableInt(rs, "age"),
                rs.getString("gender"),
                rs.getString("activity_level"),
                rs.getString("goal"),
                rs.getString("dietary_restrictions"),
                DbTime.getOffsetDateTime(rs, "created_at"),
                DbTime.getOffsetDateTime(rs, "updated_at")
        );
    }

    private Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
