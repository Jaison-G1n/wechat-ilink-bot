package com.example.ilinkbot.service.nutrition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.nutrition.TianapiNutritionClient;
import com.example.ilinkbot.config.NutritionProperties;
import com.example.ilinkbot.exception.TianapiNutritionException;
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
    void calculatesCompleteTotalsWithGramAndKilogramUnits() {
        when(client.searchFood("test-chicken")).thenReturn(List.of(food("test-chicken", "133", "19.4", "5", "2.5", "0")));
        when(client.searchFood("test-cabbage")).thenReturn(List.of(food("test-cabbage", "20", "1.5", "0.2", "3.4", "1")));

        NutritionResult result = service.calculate(new NutritionRequest(List.of(
                ingredient("test-chicken", "300", "g"), ingredient("test-cabbage", "0.5", "kg")), 2));

        assertThat(result.success()).isTrue();
        assertThat(result.calculationComplete()).isTrue();
        assertThat(result.totalCalories()).isEqualByComparingTo("499.00");
        assertThat(result.knownCaloriesSubtotal()).isEqualByComparingTo("499.00");
        assertThat(result.caloriesPerServing()).isEqualByComparingTo("249.50");
    }

    @Test
    void returnsAllMissingWeightsBeforeCallingApi() {
        NutritionResult result = service.calculate(new NutritionRequest(List.of(
                ingredient("鸡蛋", "2", "个"), ingredient("米饭", "1", "碗")), 1));
        assertThat(result.errorCode()).isEqualTo("WEIGHT_REQUIRED");
        assertThat(result.missingWeights()).hasSize(2);
        verifyNoInteractions(client);
    }

    @Test
    void neverConvertsVolumeToWeight() {
        NutritionResult result = service.calculate(new NutritionRequest(
                List.of(ingredient("牛奶", "200", "ml")), 1));
        assertThat(result.errorCode()).isEqualTo("UNIT_MISMATCH");
    }

    @Test
    void returnsKnownSubtotalButNullTotalWhenOneIngredientIsUnknown() {
        when(client.searchFood("unknown-food")).thenThrow(
                new TianapiNutritionException("NUTRITION_API_TIMEOUT", "timeout"));
        NutritionResult result = service.calculate(new NutritionRequest(List.of(
                ingredient("鸡胸肉", "200", "g"), ingredient("unknown-food", "100", "g")), 1));

        assertThat(result.success()).isTrue();
        assertThat(result.calculationComplete()).isFalse();
        assertThat(result.knownCaloriesSubtotal()).isEqualByComparingTo("266.00");
        assertThat(result.totalCalories()).isNull();
        assertThat(result.proteinGrams()).isNull();
        assertThat(result.unknownIngredients()).containsExactly("unknown-food");
    }

    @Test
    void failsWhenEveryIngredientIsUnknown() {
        when(client.searchFood("unknown-food")).thenReturn(List.of());
        NutritionResult result = service.calculate(new NutritionRequest(
                List.of(ingredient("unknown-food", "100", "g")), 1));
        assertThat(result.success()).isFalse();
        assertThat(result.calculationComplete()).isFalse();
        assertThat(result.errorCode()).isEqualTo("NUTRITION_UNAVAILABLE");
        assertThat(result.totalCalories()).isNull();
    }

    @Test
    void completesNutritionForEveryNonStapleIngredientInTheLocalRecipeCatalog() {
        List<NutritionIngredient> ingredients = List.of(
                ingredient("鸡蛋", "100", "g"), ingredient("番茄", "100", "g"),
                ingredient("猪肉", "100", "g"), ingredient("白菜", "100", "g"),
                ingredient("鸡胸肉", "100", "g"), ingredient("香菇", "100", "g"),
                ingredient("鲈鱼", "100", "g"), ingredient("猪里脊", "100", "g"),
                ingredient("青椒", "100", "g"), ingredient("花生", "100", "g"),
                ingredient("辣椒", "100", "g"), ingredient("鸡腿肉", "100", "g"),
                ingredient("西兰花", "100", "g"), ingredient("青菜", "100", "g"),
                ingredient("黄瓜", "100", "g"), ingredient("土豆", "100", "g"),
                ingredient("豆腐", "100", "g"));

        NutritionResult result = service.calculate(new NutritionRequest(ingredients, 3));

        assertThat(result.success()).isTrue();
        assertThat(result.calculationComplete()).isTrue();
        assertThat(result.unknownIngredients()).isEmpty();
        verifyNoInteractions(client);
    }

    private NutritionIngredient ingredient(String name, String quantity, String unit) {
        return new NutritionIngredient(name, new BigDecimal(quantity), unit);
    }

    private FoodNutrition food(String name, String calories, String protein, String fat, String carbs, String fiber) {
        return new FoodNutrition(name, "test", new BigDecimal(calories), new BigDecimal(protein),
                new BigDecimal(fat), new BigDecimal(carbs), new BigDecimal(fiber));
    }
}
