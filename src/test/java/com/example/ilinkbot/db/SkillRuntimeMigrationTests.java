package com.example.ilinkbot.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillRuntimeMigrationTests {

    @TempDir
    Path tempDir;

    @Test
    void migratesEmptyDatabaseWithAllSkillRuntimeTables() throws Exception {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "skill-empty.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            assertThat(tableNames(statement)).contains(
                    "skill_session", "conversation_runtime_context", "skill_confirmation",
                    "skill_idempotency_record", "skill_execution_audit", "conversation_summary");
            assertThat(columns(statement, "skill_session")).contains(
                    "session_id", "user_id", "conversation_id", "skill_code", "action_code",
                    "current_state", "collected_parameters", "expires_at", "version");
            assertThat(columns(statement, "conversation_runtime_context")).contains(
                    "conversation_id", "user_id", "active_skill_session_id", "topic_version");
            assertThat(columns(statement, "skill_confirmation")).contains(
                    "confirmation_id", "session_id", "user_id", "token_hash", "status", "expires_at");
            assertThat(columns(statement, "skill_idempotency_record")).contains("idempotency_key");
            assertThat(columns(statement, "skill_execution_audit")).contains("trace_id");
            assertThat(columns(statement, "conversation_summary")).contains(
                    "summary_id", "user_id", "conversation_id", "created_at", "topic", "version");
            assertThat(indexNames(statement, "conversation_summary")).contains("uq_conversation_summary_user");
            assertThat(indexNames(statement, "skill_session")).contains("idx_skill_session_user_conversation_state");
            assertThat(indexNames(statement, "skill_confirmation")).contains("idx_skill_confirmation_session_status");
            assertThat(indexNames(statement, "skill_execution_audit")).contains("idx_skill_execution_audit_trace");
            String sql = scalar(statement,
                    "SELECT sql FROM sqlite_master WHERE type='table' AND name='conversation_summary'");
            assertThat(sql).contains("UNIQUE (user_id, conversation_id)");
        }
    }

    @Test
    void upgradesExistingDatabaseToLatestWithoutLosingRows() throws Exception {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "skill-upgrade.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource, "28");
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO bot_user(ilink_user_id) VALUES ('existing-user')");
        }
        SkillRuntimeTestSupport.migrate(dataSource, null);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, "SELECT count(*) FROM bot_user")).isEqualTo("1");
            assertThat(tableNames(statement)).contains(
                    "skill_session", "conversation_summary", "skill_execution_audit");
        }
    }

    private List<String> tableNames(Statement statement) throws Exception {
        List<String> names = new ArrayList<>();
        try (ResultSet rs = statement.executeQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
            while (rs.next()) {
                names.add(rs.getString(1));
            }
        }
        return names;
    }

    private List<String> columns(Statement statement, String table) throws Exception {
        List<String> columns = new ArrayList<>();
        try (ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                columns.add(rs.getString("name"));
            }
        }
        return columns;
    }

    private List<String> indexNames(Statement statement, String table) throws Exception {
        List<String> names = new ArrayList<>();
        try (ResultSet rs = statement.executeQuery("PRAGMA index_list(" + table + ")")) {
            while (rs.next()) {
                names.add(rs.getString("name"));
            }
        }
        return names;
    }

    private String scalar(Statement statement, String sql) throws Exception {
        try (ResultSet rs = statement.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }
}
