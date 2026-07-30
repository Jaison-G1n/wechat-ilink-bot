package com.example.ilinkbot.db;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.db.enums.PublishSessionStatus;
import com.example.ilinkbot.db.model.PublishSessionRecord;
import com.example.ilinkbot.db.repository.PublishSessionRepository;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class PublishSessionRepositoryTests {

    @TempDir
    Path tempDir;

    @Test
    void rejectsSecondActiveSessionForSameUserDraftAndVersion() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:sqlite:" + tempDir.resolve("publish-session.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();

        NamedParameterJdbcTemplate jdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
        jdbcTemplate.getJdbcTemplate().execute("PRAGMA foreign_keys=ON");
        jdbcTemplate.getJdbcTemplate().update("INSERT INTO bot_user(ilink_user_id) VALUES (?)", "publish-user");
        PublishSessionRepository repository = new PublishSessionRepository(jdbcTemplate);

        repository.insert(record("session-1", "hash-1"));

        assertThatThrownBy(() -> repository.insert(record("session-2", "hash-2")))
                .isInstanceOf(DataAccessException.class);
    }

    private PublishSessionRecord record(String id, String tokenHash) {
        return new PublishSessionRecord(
                id, 1L, "draft-1", 1, "Title", "Body", "[]", "[\"https://cdn.example/a.jpg\"]",
                tokenHash, PublishSessionStatus.CREATED,
                OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(20), null, null, null, null, null,
                null, null);
    }
}
