package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.PantryInventoryRecord;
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
public class PantryInventoryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public List<PantryInventoryRecord> findAll(long userId) {
        return jdbc.query("SELECT * FROM pantry_inventory WHERE user_id=:userId ORDER BY normalized_name",
                Map.of("userId", userId), this::mapRow);
    }

    public Optional<PantryInventoryRecord> find(long userId, String normalizedName) {
        return jdbc.query("SELECT * FROM pantry_inventory WHERE user_id=:userId AND normalized_name=:name",
                Map.of("userId", userId, "name", normalizedName), this::mapRow).stream().findFirst();
    }

    public PantryInventoryRecord insert(long userId, String originalName, String normalizedName,
            java.math.BigDecimal quantity, String unit) {
        return jdbc.queryForObject("""
                INSERT INTO pantry_inventory(user_id, original_name, normalized_name, quantity, unit)
                VALUES (:userId,:originalName,:normalizedName,:quantity,:unit)
                RETURNING *
                """, params(userId, originalName, normalizedName, quantity, unit), this::mapRow);
    }

    public PantryInventoryRecord set(long userId, String originalName, String normalizedName,
            java.math.BigDecimal quantity, String unit) {
        return jdbc.queryForObject("""
                UPDATE pantry_inventory SET original_name=:originalName, quantity=:quantity,
                    unit=:unit, updated_at=CURRENT_TIMESTAMP
                WHERE user_id=:userId AND normalized_name=:normalizedName
                RETURNING *
                """, params(userId, originalName, normalizedName, quantity, unit), this::mapRow);
    }

    public PantryInventoryRecord add(long userId, String originalName, String normalizedName,
            java.math.BigDecimal quantity, String unit) {
        return jdbc.queryForObject("""
                UPDATE pantry_inventory SET original_name=:originalName, quantity=quantity+:quantity,
                    updated_at=CURRENT_TIMESTAMP
                WHERE user_id=:userId AND normalized_name=:normalizedName AND unit=:unit
                RETURNING *
                """, params(userId, originalName, normalizedName, quantity, unit), this::mapRow);
    }

    public Optional<PantryInventoryRecord> consume(long userId, String normalizedName,
            java.math.BigDecimal quantity, String unit) {
        List<PantryInventoryRecord> records = jdbc.query("""
                UPDATE pantry_inventory SET quantity=quantity-:quantity, updated_at=CURRENT_TIMESTAMP
                WHERE user_id=:userId AND normalized_name=:name AND unit=:unit AND quantity>=:quantity
                RETURNING *
                """, new MapSqlParameterSource().addValue("userId", userId).addValue("name", normalizedName)
                .addValue("quantity", quantity).addValue("unit", unit), this::mapRow);
        return records.stream().findFirst();
    }

    public int delete(long userId, String normalizedName) {
        return jdbc.update("DELETE FROM pantry_inventory WHERE user_id=:userId AND normalized_name=:name",
                Map.of("userId", userId, "name", normalizedName));
    }

    public int deleteIfEmpty(long userId, String normalizedName) {
        return jdbc.update("""
                DELETE FROM pantry_inventory
                WHERE user_id=:userId AND normalized_name=:name AND quantity=0
                """, Map.of("userId", userId, "name", normalizedName));
    }

    private MapSqlParameterSource params(long userId, String originalName, String normalizedName,
            java.math.BigDecimal quantity, String unit) {
        return new MapSqlParameterSource().addValue("userId", userId).addValue("originalName", originalName)
                .addValue("normalizedName", normalizedName).addValue("quantity", quantity).addValue("unit", unit);
    }

    private PantryInventoryRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new PantryInventoryRecord(rs.getLong("id"), rs.getLong("user_id"), rs.getString("original_name"),
                rs.getString("normalized_name"), rs.getBigDecimal("quantity"), rs.getString("unit"),
                DbTime.getOffsetDateTime(rs, "created_at"), DbTime.getOffsetDateTime(rs, "updated_at"));
    }
}
