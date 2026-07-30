package com.example.ilinkbot.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class HealthDatabaseMigrationTests {

    @TempDir Path tempDir;

    @Test
    void migratesEmptyDatabaseAndCreatesHealthAndPantryContracts() throws Exception {
        DataSource dataSource = dataSource("fresh.sqlite");
        migrate(dataSource, null);

        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=ON");
            assertThat(columns(statement, "user_health_profile")).contains(
                    "weight_kg", "height_cm", "age", "gender", "activity_level", "goal", "dietary_restrictions");
            assertThat(columns(statement, "pantry_inventory")).containsExactlyInAnyOrder(
                    "id", "user_id", "original_name", "normalized_name", "quantity", "unit", "created_at", "updated_at");
            assertThat(scalar(statement, "PRAGMA foreign_keys")).isEqualTo("1");
            assertThat(rows(statement, "PRAGMA foreign_key_check")).isEmpty();
            String pantrySql = scalar(statement,
                    "SELECT sql FROM sqlite_master WHERE type='table' AND name='pantry_inventory'");
            assertThat(pantrySql).contains("UNIQUE (user_id, normalized_name)", "ON DELETE CASCADE");
            assertThat(indexNames(statement, "pantry_inventory")).contains("idx_pantry_user_updated");
            assertThat(columns(statement, "recipe_template")).contains(
                    "id", "name", "dish_type", "spicy", "cost_tier", "enabled");
            assertThat(columns(statement, "recipe_template_ingredient")).contains(
                    "recipe_id", "name", "quantity_per_person", "unit", "pantry_staple");
            assertThat(scalar(statement, "SELECT count(*) FROM recipe_template")).isEqualTo("13");
            assertThat(scalar(statement, "SELECT count(*) FROM recipe_template_ingredient")).isEqualTo("49");
            assertThat(indexNames(statement, "recipe_template")).contains("idx_recipe_template_selection");
            assertThat(columns(statement, "publish_session")).contains(
                    "draft_id", "token_hash", "status", "expires_at", "post_url");
            assertThat(indexNames(statement, "publish_session")).contains("idx_publish_session_expiry");
            assertThat(indexNames(statement, "publish_session")).contains("uq_publish_session_active_draft");
            assertThat(rows(statement, "PRAGMA foreign_key_check")).isEmpty();
        }
    }

    @Test
    void preservesV8ProfileRowsAndLegacyGoalDuringV9Upgrade() throws Exception {
        DataSource dataSource = dataSource("legacy.sqlite");
        migrate(dataSource, "8");
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO bot_user(ilink_user_id) VALUES ('legacy-user')");
            statement.executeUpdate("""
                    INSERT INTO user_health_profile(user_id, weight_kg, height_cm, age, gender, activity_level, goal)
                    VALUES (1, 70, 175, 30, 'MALE', 'MODERATELY_ACTIVE', 'MAINTAIN')
                    """);
            statement.executeUpdate("""
                    INSERT INTO workout_plan(user_id,total_target_calories,total_estimated_calories,plan_date,status)
                    VALUES (1,300,280,'2026-07-24','ACTIVE')
                    """);
            statement.executeUpdate("""
                    INSERT INTO workout_plan_item(plan_id,exercise_type,exercise_name,duration_minutes,intensity,estimated_calories)
                    VALUES (1,'RUNNING','慢跑',30,'MEDIUM',280)
                    """);
            statement.executeUpdate("""
                    INSERT INTO activity_record(user_id,plan_item_id,exercise_type,exercise_name,duration_minutes,
                        intensity,actual_calories,exercise_time)
                    VALUES (1,1,'RUNNING','慢跑',25,'MEDIUM',230,'2026-07-24T18:00:00+08:00')
                    """);
        }

        migrate(dataSource, null);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=ON");
            assertThat(scalar(statement, "SELECT count(*) FROM user_health_profile")).isEqualTo("1");
            assertThat(scalar(statement, "SELECT goal FROM user_health_profile WHERE user_id=1")).isEqualTo("MAINTAIN");
            assertThat(scalar(statement, "SELECT count(*) FROM workout_plan")).isEqualTo("1");
            assertThat(scalar(statement, "SELECT count(*) FROM workout_plan_item")).isEqualTo("1");
            assertThat(scalar(statement, "SELECT count(*) FROM activity_record")).isEqualTo("1");
            assertThat(scalar(statement, "SELECT intensity FROM workout_plan_item WHERE id=1")).isEqualTo("MODERATE");
            statement.executeUpdate("""
                    INSERT INTO workout_plan(user_id,total_target_calories,total_estimated_calories,plan_date,status)
                    VALUES (1,200,190,'2026-07-25','PLANNED')
                    """);
            assertThat(rows(statement, "PRAGMA foreign_key_check")).isEmpty();
            assertThat(indexNames(statement, "user_health_profile")).anyMatch(name -> name.startsWith("sqlite_autoindex"));
        }
    }

    private DataSource dataSource(String name) {
        return new DriverManagerDataSource("jdbc:sqlite:" + tempDir.resolve(name).toAbsolutePath());
    }

    private void migrate(DataSource dataSource, String target) {
        var config = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
        if (target != null) config.target(MigrationVersion.fromVersion(target));
        config.load().migrate();
    }

    private List<String> columns(Statement statement, String table) throws Exception {
        List<String> values = new ArrayList<>();
        try (ResultSet result = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (result.next()) values.add(result.getString("name"));
        }
        return values;
    }

    private List<String> indexNames(Statement statement, String table) throws Exception {
        List<String> values = new ArrayList<>();
        try (ResultSet result = statement.executeQuery("PRAGMA index_list(" + table + ")")) {
            while (result.next()) values.add(result.getString("name"));
        }
        return values;
    }

    private String scalar(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }

    private List<String> rows(Statement statement, String sql) throws Exception {
        List<String> values = new ArrayList<>();
        try (ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) values.add(result.getString(1));
        }
        return values;
    }
}
