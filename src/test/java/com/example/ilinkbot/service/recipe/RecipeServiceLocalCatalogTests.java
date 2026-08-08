package com.example.ilinkbot.service.recipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.example.ilinkbot.db.repository.RecipeTemplateRepository;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import java.nio.file.Path;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class RecipeServiceLocalCatalogTests {

    @TempDir Path tempDir;

    @Test
    void selectsScaledNonSpicyHomeDishesFromDatabaseWithoutCallingModel() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:sqlite:" + tempDir.resolve("recipes.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        ChatModel chatModel = mock(ChatModel.class);
        RecipeService service = new RecipeService(chatModel,
                new RecipeTemplateRepository(new JdbcTemplate(dataSource)));
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(3);
        request.setBudget(100.0);
        request.setAvoidFood("不吃辣");
        request.setDishRequirement("今晚想吃两荤一素，超预算就换便宜一点的菜");

        var result = service.generate(request, List.of(pantry("鸡蛋"), pantry("番茄"), pantry("白菜")), null);
        String instructions = service.generateInstructions(result);

        assertThat(result.success()).isTrue();
        assertThat(result.menu()).extracting("name")
                .containsExactly("番茄炒蛋", "白菜炒肉", "清炒白菜");
        assertThat(result.menu()).extracting("type").containsExactly("荤菜", "荤菜", "素菜");
        assertThat(result.menu().getFirst().getIngredients())
                .anySatisfy(ingredient -> {
                    assertThat(ingredient.name()).isEqualTo("番茄");
                    assertThat(ingredient.quantity()).isEqualByComparingTo("360");
                    assertThat(ingredient.unit()).isEqualTo("g");
                });
        assertThat(result.menu()).noneMatch(item -> item.getName().contains("宫保") || item.getName().contains("酸辣"));
        assertThat(instructions).contains("番茄炒蛋", "白菜炒肉", "清炒白菜", "制作步骤");
        verifyNoInteractions(chatModel);
    }

    @Test
    void adjustmentStillUsesLocalCatalogWithoutCallingModel() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:sqlite:" + tempDir.resolve("adjustment-recipes.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        ChatModel chatModel = mock(ChatModel.class);
        RecipeService service = new RecipeService(chatModel,
                new RecipeTemplateRepository(new JdbcTemplate(dataSource)));
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(3);
        request.setBudget(100.0);
        request.setAvoidFood("不吃辣");
        request.setDishRequirement("两荤一素");

        var result = service.generate(request, List.of(pantry("鸡蛋"), pantry("番茄"), pantry("白菜")),
                "营养数据不完整，请改用常见食材");

        assertThat(result.success()).isTrue();
        assertThat(result.menu()).hasSize(3);
        verifyNoInteractions(chatModel);
    }

    @Test
    void replacesAnExcludedVegetableWithAnotherLocalDish() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:sqlite:" + tempDir.resolve("excluded-dish-recipes.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        ChatModel chatModel = mock(ChatModel.class);
        RecipeService service = new RecipeService(chatModel,
                new RecipeTemplateRepository(new JdbcTemplate(dataSource)));
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(3);
        request.setAvoidFood("不吃辣");
        request.setDishRequirement("两荤一素");
        request.setExcludedDishNames(List.of("清炒白菜"));

        var result = service.generate(request, List.of(pantry("鸡蛋"), pantry("番茄"), pantry("白菜")), null);

        assertThat(result.success()).isTrue();
        assertThat(result.menu()).extracting("name").doesNotContain("清炒白菜");
        assertThat(result.menu()).extracting("name").contains("家常豆腐");
        verifyNoInteractions(chatModel);
    }

    @Test
    void prefersMeatDishesThatUseStockedChickenBreast() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:sqlite:" + tempDir.resolve("chicken-pantry.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        ChatModel chatModel = mock(ChatModel.class);
        RecipeService service = new RecipeService(chatModel,
                new RecipeTemplateRepository(new JdbcTemplate(dataSource)));
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(3);
        request.setBudget(100.0);
        request.setDishRequirement("两荤一素");

        var result = service.generate(request,
                List.of(pantry("鸡胸肉"), pantry("西兰花"), pantry("鸡蛋"), pantry("番茄")), null);

        assertThat(result.success()).isTrue();
        assertThat(result.menu()).extracting("name")
                .containsExactly("番茄炒蛋", "香菇滑鸡", "蒜蓉西兰花");
        verifyNoInteractions(chatModel);
    }

    private PantryItem pantry(String name) {
        PantryItem item = new PantryItem();
        item.setName(name);
        return item;
    }
}
