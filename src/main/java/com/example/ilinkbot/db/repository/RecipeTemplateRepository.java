package com.example.ilinkbot.db.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class RecipeTemplateRepository {

    private final JdbcTemplate jdbc;

    public List<RecipeTemplate> findEnabled() {
        return jdbc.query("""
                SELECT t.id, t.name, t.dish_type, t.spicy, t.cost_tier, t.instructions,
                       i.name AS ingredient_name, i.quantity_per_person, i.unit,
                       i.pantry_staple
                FROM recipe_template t
                JOIN recipe_template_ingredient i ON i.recipe_id=t.id
                WHERE t.enabled=1
                ORDER BY t.id, i.sort_order, i.id
                """, (ResultSetExtractor<List<RecipeTemplate>>) this::collect);
    }

    private List<RecipeTemplate> collect(ResultSet resultSet) throws SQLException {
        Map<Long, TemplateBuilder> templates = new LinkedHashMap<>();
        while (resultSet.next()) {
            long id = resultSet.getLong("id");
            TemplateBuilder template = templates.computeIfAbsent(id, ignored -> new TemplateBuilder(
                    id,
                    resultSetValue(resultSet, "name"),
                    resultSetValue(resultSet, "dish_type"),
                    intValue(resultSet, "spicy") == 1,
                    intValue(resultSet, "cost_tier"),
                    resultSetValue(resultSet, "instructions")
            ));
            template.ingredients.add(new RecipeIngredient(
                    resultSetValue(resultSet, "ingredient_name"),
                    resultSet.getBigDecimal("quantity_per_person"),
                    resultSetValue(resultSet, "unit"),
                    intValue(resultSet, "pantry_staple") == 1
            ));
        }
        return templates.values().stream().map(TemplateBuilder::build).toList();
    }

    private String resultSetValue(ResultSet resultSet, String column) {
        try {
            return resultSet.getString(column);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read recipe template column " + column, exception);
        }
    }

    private int intValue(ResultSet resultSet, String column) {
        try {
            return resultSet.getInt(column);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read recipe template column " + column, exception);
        }
    }

    public record RecipeTemplate(
            long id,
            String name,
            String dishType,
            boolean spicy,
            int costTier,
            String instructions,
            List<RecipeIngredient> ingredients
    ) {
        public RecipeTemplate {
            ingredients = List.copyOf(ingredients);
        }
    }

    public record RecipeIngredient(
            String name,
            BigDecimal quantityPerPerson,
            String unit,
            boolean pantryStaple
    ) {}

    private static final class TemplateBuilder {
        private final long id;
        private final String name;
        private final String dishType;
        private final boolean spicy;
        private final int costTier;
        private final String instructions;
        private final List<RecipeIngredient> ingredients = new ArrayList<>();

        private TemplateBuilder(long id, String name, String dishType, boolean spicy, int costTier,
                String instructions) {
            this.id = id;
            this.name = name;
            this.dishType = dishType;
            this.spicy = spicy;
            this.costTier = costTier;
            this.instructions = instructions;
        }

        private RecipeTemplate build() {
            return new RecipeTemplate(id, name, dishType, spicy, costTier, instructions, ingredients);
        }
    }
}
