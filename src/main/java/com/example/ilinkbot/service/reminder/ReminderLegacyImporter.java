package com.example.ilinkbot.service.reminder;

import com.example.ilinkbot.config.ReminderProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReminderLegacyImporter {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final ReminderProperties properties;
    private final ReminderService reminderService;

    @EventListener(ApplicationReadyEvent.class)
    public void importLegacyReminders() {
        if (!properties.isLegacyImportEnabled()) {
            return;
        }
        Path path = properties.getLegacyDbPath();
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + path.toString())) {
            if (!hasColumn(connection, "user_id")) {
                log.warn("Legacy reminder database has no user_id column; no reminders imported path={}", path);
                return;
            }
            boolean hasNotified = hasColumn(connection, "notified");
            String notifiedFilter = hasNotified ? " AND notified=0" : "";
            String sql = "SELECT id,user_id,title,remind_at,content FROM reminder "
                    + "WHERE cancelled=0" + notifiedFilter;
            int imported = 0;
            try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    OffsetDateTime remindAt = parseDateTime(rows.getString("remind_at"));
                    if (remindAt == null) {
                        log.warn("Skipping legacy reminder with invalid time id={}", rows.getString("id"));
                        continue;
                    }
                    if (reminderService.importLegacyReminder(
                            rows.getString("id"),
                            rows.getString("user_id"),
                            rows.getString("title"),
                            rows.getString("content"),
                            remindAt)) {
                        imported++;
                    }
                }
            }
            if (imported > 0) {
                log.info("Legacy reminder import completed imported={} path={}", imported, path);
            }
        } catch (SQLException exception) {
            log.warn("Legacy reminder import failed path={} exceptionType={}",
                    path, exception.getClass().getSimpleName(), exception);
        }
    }

    private boolean hasColumn(Connection connection, String column) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("PRAGMA table_info(reminder)")) {
            while (rows.next()) {
                if (column.equalsIgnoreCase(rows.getString("name"))) {
                    return true;
                }
            }
            return false;
        }
    }

    private OffsetDateTime parseDateTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(value).atZone(ZONE).toOffsetDateTime();
            } catch (DateTimeParseException ignoredAgain) {
                return null;
            }
        }
    }
}
