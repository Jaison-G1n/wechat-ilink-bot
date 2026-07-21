package com.example.ilinkbot.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

public abstract class SqliteIntegrationTestBase {

    private static final Path DATABASE_PATH = createDatabasePath();

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> value(
                "TEST_SPRING_DATASOURCE_URL",
                "jdbc:sqlite:" + DATABASE_PATH.toAbsolutePath().toString().replace('\\', '/')
        ));
        registry.add("spring.datasource.username", () -> "");
        registry.add("spring.datasource.password", () -> "");
        registry.add("ilink.auto-start", () -> "false");
        registry.add("vision.model.enabled", () -> "false");
        registry.add("audio.model.enabled", () -> "false");
        registry.add("image-generation.model.enabled", () -> "false");
    }

    private static String value(String envName, String defaultValue) {
        String configured = System.getenv(envName);
        return configured == null || configured.isBlank() ? defaultValue : configured;
    }

    private static Path createDatabasePath() {
        try {
            Path directory = Files.createTempDirectory("wechat-ilink-bot-sqlite-test-");
            return directory.resolve("wechat-ilink-bot-test.sqlite");
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create SQLite test database path", e);
        }
    }
}
