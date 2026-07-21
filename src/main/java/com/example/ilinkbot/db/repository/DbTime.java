package com.example.ilinkbot.db.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.util.StringUtils;

final class DbTime {

    private static final DateTimeFormatter SQLITE_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private DbTime() {
    }

    static OffsetDateTime getOffsetDateTime(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        if (value.contains("T")) {
            return OffsetDateTime.parse(value);
        }
        return LocalDateTime.parse(value, SQLITE_TIMESTAMP).atOffset(ZoneOffset.UTC);
    }
}
