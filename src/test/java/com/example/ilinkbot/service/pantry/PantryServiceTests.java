package com.example.ilinkbot.service.pantry;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.repository.PantryInventoryRepository;
import com.example.ilinkbot.model.pantry.PantryRequest;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import java.util.concurrent.Executors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class PantryServiceTests {

    @TempDir Path tempDir;
    private PantryService service;
    private NamedParameterJdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:sqlite:" + tempDir.resolve("pantry.sqlite").toAbsolutePath() + "?busy_timeout=5000");
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new NamedParameterJdbcTemplate(dataSource);
        jdbc.getJdbcTemplate().update("INSERT INTO bot_user(ilink_user_id) VALUES ('u1'),('u2')");
        service = new PantryService(new PantryInventoryRepository(jdbc));
    }

    @Test
    void isolatesUsersAndConvertsOnlyDeterministicUnits() {
        assertThat(service.update(1, request("add", "鸡胸肉", "0.5", "kg")).success()).isTrue();
        assertThat(service.listByDatabaseUserId(1).items().getFirst().quantity()).isEqualByComparingTo("500");
        assertThat(service.listByDatabaseUserId(1).items().getFirst().unit()).isEqualTo("g");
        assertThat(service.listByDatabaseUserId(2).items()).isEmpty();

        assertThat(service.update(1, request("add", "鸡胸肉", "1", "个")).errorCode())
                .isEqualTo("UNIT_MISMATCH");
        assertThat(service.update(1, request("add", "牛奶", "1", "L")).updatedItem().quantity())
                .isEqualByComparingTo("1000");
    }

    @Test
    void conditionalConsumeNeverMakesInventoryNegative() {
        service.update(1, request("set", "鸡蛋", "5", "个"));
        assertThat(service.update(1, request("consume", "鸡蛋", "4", "个")).success()).isTrue();
        assertThat(service.update(1, request("consume", "鸡蛋", "2", "个")).errorCode())
                .isEqualTo("INSUFFICIENT_STOCK");
        BigDecimal quantity = jdbc.getJdbcTemplate().queryForObject(
                "SELECT quantity FROM pantry_inventory WHERE user_id=1 AND normalized_name='鸡蛋'", BigDecimal.class);
        assertThat(quantity).isEqualByComparingTo("1");
    }

    @Test
    void concurrentConsumeAllowsOnlyOneCompetingDeduction() throws Exception {
        service.update(1, request("set", "鸡蛋", "5", "个"));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> service.update(1, request("consume", "鸡蛋", "4", "个")));
            var second = executor.submit(() -> service.update(1, request("consume", "鸡蛋", "4", "个")));
            var results = List.of(first.get(), second.get());
            assertThat(results).filteredOn(result -> result.success()).hasSize(1);
            assertThat(results).filteredOn(result -> "INSUFFICIENT_STOCK".equals(result.errorCode())).hasSize(1);
        }
        BigDecimal quantity = jdbc.getJdbcTemplate().queryForObject(
                "SELECT quantity FROM pantry_inventory WHERE user_id=1 AND normalized_name='鸡蛋'", BigDecimal.class);
        assertThat(quantity).isEqualByComparingTo("1");
    }

    private PantryRequest request(String action, String name, String quantity, String unit) {
        return new PantryRequest(action, name, new BigDecimal(quantity), unit);
    }
}
