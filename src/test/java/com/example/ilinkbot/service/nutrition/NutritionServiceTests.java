package com.example.ilinkbot.service.nutrition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.nutrition.TianapiNutritionClient;
import com.example.ilinkbot.config.NutritionProperties;
import com.example.ilinkbot.model.nutrition.FoodNutrition;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NutritionServiceTests {

    private TianapiNutritionClient client;
    private NutritionService service;

    @BeforeEach
    void setUp() {
        client = mock(TianapiNutritionClient.class);
        NutritionProperties properties = new NutritionProperties();
        properties.setApiKey("test-key");
        service = new NutritionService(client, properties);
    }

    @Test
    void calculatesTotalsAndPerServingWithGramAndKilogramUnits() {
        when(client.searchFood("鸡胸肉")).thenReturn(List.of(food("鸡胸肉", "133", "19.4", "5", "2.5", "0")));
        when(client.searchFood("白菜")).thenReturn(List.of(food("白菜", "20", "1.5", "0.2", "3.4", "1")));

        NutritionResult result = service.calculate(new NutritionRequest(List.of(
                ingredient("鸡胸肉", "300", "g"),
                ingredient("白菜", "0.5", "kg")
        ), 2));

        assertThat(result.success()).isTrue();
        assertThat(result.totalCalories()).isEqualByComparingTo("499.00");
        assertThat(result.proteinGrams()).isEqualByComparingTo("65.70");
        assertThat(result.caloriesPerServing()).isEqualByComparingTo("249.50");
        assertThat(result.ingredients()).hasSize(2);
    }

    @Test
    void returnsAllMissingWeightsBeforeCallingApi() {
        NutritionResult result = service.calculate(new NutritionRequest(List.of(
                ingredient("鸡蛋", "2", "个"),
                ingredient("米饭", "1", "碗"),
                ingredient("鸡胸肉", "200", "g")
        ), 2));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("WEIGHT_REQUIRED");
        assertThat(result.missingWeights()).extracting(item -> item.name()).containsExactly("鸡蛋", "米饭");
        verifyNoInteractions(client);
    }

    @Test
    void rejectsInvalidUnitAndReportsAmbiguousFood() {
        NutritionResult invalid = service.calculate(new NutritionRequest(
                List.of(ingredient("牛奶", "200", "升")), 1));
        assertThat(invalid.errorCode()).isEqualTo("INVALID_UNIT");

        when(client.searchFood("牛肉")).thenReturn(List.of(
                food("牛肉干", "550", "45", "40", "1", "0"),
                food("酱牛肉", "246", "31", "11", "3", "0")
        ));
        NutritionResult ambiguous = service.calculate(new NutritionRequest(
                List.of(ingredient("牛肉", "200", "克")), 1));
        assertThat(ambiguous.errorCode()).isEqualTo("AMBIGUOUS_FOOD");
        assertThat(ambiguous.errorMessage()).contains("牛肉干", "酱牛肉");
    }

    /** 创建测试食材输入。 */
    private NutritionIngredient ingredient(String name, String quantity, String unit) {
        return new NutritionIngredient(name, new BigDecimal(quantity), unit);
    }

    /** 创建每100克营养数据。 */
    private FoodNutrition food(String name, String calories, String protein, String fat, String carbs, String fiber) {
        return new FoodNutrition(name, "测试分类", new BigDecimal(calories), new BigDecimal(protein),
                new BigDecimal(fat), new BigDecimal(carbs), new BigDecimal(fiber));
    }
}
