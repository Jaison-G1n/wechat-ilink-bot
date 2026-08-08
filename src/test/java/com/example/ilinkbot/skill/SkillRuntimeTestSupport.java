package com.example.ilinkbot.skill;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

public final class SkillRuntimeTestSupport {

    private SkillRuntimeTestSupport() {
    }

    public static DataSource dataSource(Path dir, String name) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.sqlite.JDBC");
        dataSource.setUrl("jdbc:sqlite:" + dir.resolve(name).toAbsolutePath().toString().replace("\\", "/"));
        return dataSource;
    }

    public static void migrate(DataSource dataSource) {
        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    public static void migrate(DataSource dataSource, String target) {
        org.flywaydb.core.api.configuration.FluentConfiguration config =
                Flyway.configure().dataSource(dataSource);
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }

    public static NamedParameterJdbcTemplate jdbc(DataSource dataSource) {
        return new NamedParameterJdbcTemplate(dataSource);
    }

    public static ObjectMapper mapper() {
        // 与生产 JacksonConfig 保持一致：支持 Java 8 时间类型，日期输出 ISO 字符串。
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return mapper;
    }

    public static ClockProvider clock() {
        return new ClockProvider();
    }

    public static SkillRuntimeProperties properties() {
        SkillRuntimeProperties properties = new SkillRuntimeProperties();
        properties.setEnabled(true);
        properties.setBotId("test-bot");
        properties.setSessionTtl(Duration.ofHours(24));
        properties.setConfirmationTtl(Duration.ofMinutes(10));
        properties.setMaxUnrelatedTurns(3);
        properties.setIntentModelEnabled(true);
        return properties;
    }

    public static RequestContext request(String userId, long databaseUserId, String conversationId, String text) {
        return new RequestContext(userId, databaseUserId, conversationId, "WECHAT", "test-bot",
                "zh-CN", "Asia/Shanghai", "req-1", "trc-1", text, java.time.Instant.now(),
                true, List.of("USER"), List.of(), null);
    }
}
