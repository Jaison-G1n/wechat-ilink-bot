package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.model.grocery.GroceryCostResult;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import com.example.ilinkbot.model.grocery.ShoppingListResult;
import com.example.ilinkbot.model.nutrition.IngredientNutrition;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.grocery.GroceryPriceEstimator;
import com.example.ilinkbot.service.grocery.GroceryService;
import com.example.ilinkbot.service.grocery.LocalGroceryPriceCatalog;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeRequirementService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DinnerBudgetPlanningSkillTests {

    private final UserHealthProfileService profileService = mock(UserHealthProfileService.class);
    private final PantryService pantryService = mock(PantryService.class);
    private final RecipeService recipeService = mock(RecipeService.class);
    private final RecipeRequirementService requirementService = mock(RecipeRequirementService.class);
    private final NutritionService nutritionService = mock(NutritionService.class);
    private final GroceryService groceryService = mock(GroceryService.class);
    private final DinnerBudgetPlanningSkill skill = new DinnerBudgetPlanningSkill(
            profileService, pantryService, recipeService, requirementService,
            nutritionService, groceryService, new BudgetValidator());
    private final ClockProvider clock = new ClockProvider();
    private RequestContext context;

    @BeforeEach
    void setUp() {
        context = new RequestContext("u1", 1L, "conv1", "WECHAT", "bot", "zh-CN", "Asia/Shanghai",
                "req", "trc", "帮我安排两人晚餐", Instant.now(), true, List.of(), List.of(), null);
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        when(pantryService.listByDatabaseUserId(1L)).thenReturn(PantryResult.list(
                List.of(new PantryResult.PantryItem("鸡蛋", BigDecimal.ONE, "个"))));
        when(requirementService.parse(anyString())).thenReturn(new UserRecipeRequest());
    }

    @Test
    void missingPeopleCountReturnsNeedsInput() {
        SkillResult<?> result = skill.handle(context, session("PLAN_DINNER"),
                new DinnerBudgetPlanningSkill.DinnerParameters(null, null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        assertThat(result.missingFields()).extracting(field -> field.field()).contains("peopleCount");
    }

    @Test
    void generatesPlanWithoutDeductingInventoryOrWritingRecords() {
        RecipePlanResult candidate = plan("西红柿炒鸡蛋");
        when(recipeService.generate(any(UserRecipeRequest.class), any(), any())).thenReturn(candidate);
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(600), BigDecimal.valueOf(30), BigDecimal.valueOf(20),
                BigDecimal.valueOf(60), BigDecimal.valueOf(5), 2, List.of()));
        when(groceryService.generateShoppingList(any(), any())).thenReturn(ShoppingListResult.success(
                List.of(ShoppingItem.unpriced("西红柿", BigDecimal.valueOf(2), "个")), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(GroceryCostResult.success(
                BigDecimal.valueOf(30), BigDecimal.valueOf(100),
                List.of(ShoppingItem.unpriced("西红柿", BigDecimal.valueOf(2), "个"))));

        SkillResult<?> result = skill.handle(context, session("PLAN_DINNER"),
                new DinnerBudgetPlanningSkill.DinnerParameters(2, 100.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        DinnerBudgetPlanningSkill.DinnerPlanResult planResult =
                (DinnerBudgetPlanningSkill.DinnerPlanResult) result.structuredData();
        assertThat(planResult.plan().success()).isTrue();
        assertThat(result.userMessage()).contains("不会扣减库存");
        verify(recipeService).generate(any(UserRecipeRequest.class), any(), any());
        verify(pantryService).listByDatabaseUserId(1L);
        verify(nutritionService).calculate(any());
        verify(groceryService).generateShoppingList(any(), any());
    }

    @Test
    void budgetOverAdjustsAtMostTwiceAndStops() {
        RecipePlanResult first = plan("红烧肉");
        RecipePlanResult second = plan("清蒸鱼");
        RecipePlanResult third = plan("白灼虾");
        when(recipeService.generate(any(UserRecipeRequest.class), any(), any()))
                .thenReturn(first, second, third);
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(600), BigDecimal.valueOf(30), BigDecimal.valueOf(20),
                BigDecimal.valueOf(60), BigDecimal.valueOf(5), 2, List.of()));
        when(groceryService.generateShoppingList(any(), any())).thenReturn(ShoppingListResult.success(
                List.of(ShoppingItem.unpriced("食材", BigDecimal.ONE, "份")), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(GroceryCostResult.success(
                BigDecimal.valueOf(150), BigDecimal.valueOf(100),
                List.of(ShoppingItem.unpriced("食材", BigDecimal.ONE, "份"))));

        SkillResult<?> result = skill.handle(context, session("PLAN_DINNER"),
                new DinnerBudgetPlanningSkill.DinnerParameters(2, 100.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        DinnerBudgetPlanningSkill.DinnerPlanResult planResult =
                (DinnerBudgetPlanningSkill.DinnerPlanResult) result.structuredData();
        assertThat(planResult.adjustments()).hasSize(2);
        verify(recipeService, times(3)).generate(any(UserRecipeRequest.class), any(), any());
    }

    @Test
    void duplicateFingerprintStopsLoopWithWarning() {
        RecipePlanResult candidate = plan("西红柿炒鸡蛋");
        when(recipeService.generate(any(UserRecipeRequest.class), any(), any())).thenReturn(candidate);
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(600), BigDecimal.valueOf(30), BigDecimal.valueOf(20),
                BigDecimal.valueOf(60), BigDecimal.valueOf(5), 2, List.of()));
        when(groceryService.generateShoppingList(any(), any())).thenReturn(ShoppingListResult.success(
                List.of(ShoppingItem.unpriced("鸡蛋", BigDecimal.ONE, "个")), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(GroceryCostResult.success(
                BigDecimal.valueOf(150), BigDecimal.valueOf(100),
                List.of(ShoppingItem.unpriced("鸡蛋", BigDecimal.ONE, "个"))));

        SkillResult<?> result = skill.handle(context, session("PLAN_DINNER"),
                new DinnerBudgetPlanningSkill.DinnerParameters(2, 100.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        DinnerBudgetPlanningSkill.DinnerPlanResult planResult =
                (DinnerBudgetPlanningSkill.DinnerPlanResult) result.structuredData();
        assertThat(planResult.warnings()).anyMatch(warning -> warning.contains("重复"));
        verify(recipeService, times(2)).generate(any(UserRecipeRequest.class), any(), any());
    }

    @Test
    void shoppingListDeductsMatchingPantryStockEndToEnd() {
        when(pantryService.listByDatabaseUserId(1L)).thenReturn(PantryResult.list(List.of(
                new PantryResult.PantryItem("鸡胸肉", new BigDecimal("500"), "g"),
                new PantryResult.PantryItem("西兰花", new BigDecimal("300"), "g"),
                new PantryResult.PantryItem("鸡蛋", new BigDecimal("6"), "个"),
                new PantryResult.PantryItem("番茄", new BigDecimal("4"), "个"))));
        when(recipeService.generate(any(UserRecipeRequest.class), any(), any()))
                .thenReturn(threeDishPlan());
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(960), BigDecimal.valueOf(38), BigDecimal.valueOf(11),
                BigDecimal.valueOf(16), BigDecimal.valueOf(5), 3, List.of()));
        GroceryService realGrocery = new GroceryService(
                new LocalGroceryPriceCatalog(), mock(GroceryPriceEstimator.class));
        DinnerBudgetPlanningSkill realSkill = new DinnerBudgetPlanningSkill(
                profileService, pantryService, recipeService, requirementService,
                nutritionService, realGrocery, new BudgetValidator());

        SkillResult<?> result = realSkill.handle(context, session("PLAN_DINNER"),
                new DinnerBudgetPlanningSkill.DinnerParameters(3, 100.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        DinnerBudgetPlanningSkill.DinnerPlanResult planResult =
                (DinnerBudgetPlanningSkill.DinnerPlanResult) result.structuredData();
        assertThat(planResult.shopping().shoppingItems()).extracting("name")
                .containsExactly("香菇");
    }

    private RecipePlanResult plan(String name) {
        MenuItem item = new MenuItem();
        item.setName(name);
        item.setType("荤菜");
        item.setIngredients(List.of(new PlannedIngredient("鸡肉", BigDecimal.valueOf(200), "克")));
        return RecipePlanResult.success(List.of(item), List.of());
    }

    private RecipePlanResult threeDishPlan() {
        return RecipePlanResult.success(List.of(
                dish("番茄炒蛋", "荤菜", "鸡蛋", "150", "g", "番茄", "360", "g"),
                dish("香菇滑鸡", "荤菜", "鸡胸肉", "360", "g", "香菇", "150", "g"),
                dish("蒜蓉西兰花", "素菜", "西兰花", "180", "g")), List.of());
    }

    private MenuItem dish(String name, String type, String... ingredients) {
        MenuItem item = new MenuItem();
        item.setName(name);
        item.setType(type);
        List<PlannedIngredient> list = new java.util.ArrayList<>();
        for (int index = 0; index < ingredients.length; index += 3) {
            list.add(new PlannedIngredient(ingredients[index],
                    new BigDecimal(ingredients[index + 1]), ingredients[index + 2]));
        }
        item.setIngredients(list);
        return item;
    }

    private UserHealthProfileRecord profile() {
        return new UserHealthProfileRecord(1L, 1L, 70.0, 175.0, 30, "MALE", "MODERATELY_ACTIVE",
                "MAINTENANCE", "不吃辣", OffsetDateTime.now(), OffsetDateTime.now());
    }

    private SkillSession session(String action) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "DINNER_BUDGET_PLANNING", 1, action,
                SkillSessionState.ACTIVE, Map.of("userText", "帮我安排两人晚餐"), List.of(), List.of(),
                null, "topic", Map.of(), List.of(), null, null, 1, now.plusSeconds(3600), now, now, 0);
    }
}
