package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.ExerciseEnergyLedgerRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ExerciseEnergyLedgerRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ExerciseEnergyLedgerRecord insert(ExerciseEnergyLedgerRecord record) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", record.userId())
                .addValue("recordDate", record.recordDate())
                .addValue("entryType", record.entryType())
                .addValue("calories", record.calories())
                .addValue("energyDirection", record.energyDirection())
                .addValue("sourceType", record.sourceType())
                .addValue("sourceId", record.sourceId())
                .addValue("description", record.description());

        return jdbcTemplate.queryForObject(
                """
                INSERT INTO exercise_energy_ledger (user_id, record_date, entry_type, calories,
                    energy_direction, source_type, source_id, description)
                VALUES (:userId, :recordDate, :entryType, :calories,
                    :energyDirection, :sourceType, :sourceId, :description)
                RETURNING *
                """,
                params,
                this::mapRow
        );
    }

    public record EnergySummary(
        double plannedCalories,
        double actualCalories
    ) {}

    public EnergySummary sumByUserIdAndDate(long userId, String recordDate) {
        List<ExerciseEnergyLedgerRecord> records = jdbcTemplate.query(
                """
                SELECT * FROM exercise_energy_ledger
                WHERE user_id = :userId AND record_date = :recordDate
                AND energy_direction = 'OUT'
                """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("recordDate", recordDate),
                this::mapRow
        );

        double planned = records.stream()
                .filter(r -> "PLANNED".equals(r.entryType()))
                .mapToDouble(ExerciseEnergyLedgerRecord::calories)
                .sum();
        double actual = records.stream()
                .filter(r -> "ACTUAL".equals(r.entryType()))
                .mapToDouble(ExerciseEnergyLedgerRecord::calories)
                .sum();
        return new EnergySummary(planned, actual);
    }

    private ExerciseEnergyLedgerRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ExerciseEnergyLedgerRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("record_date"),
                rs.getString("entry_type"),
                rs.getDouble("calories"),
                rs.getString("energy_direction"),
                rs.getString("source_type"),
                nullableLong(rs, "source_id"),
                rs.getString("description"),
                DbTime.getOffsetDateTime(rs, "created_at")
        );
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
