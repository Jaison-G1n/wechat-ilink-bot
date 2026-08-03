package com.example.ilinkbot.service.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.service.energy.EnergyInService;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HealthPlanningServiceTests {
    private BotUserResolver resolver;
    private UserHealthProfileService profiles;
    private PantryService pantry;
    private RecipeService recipes;
    private NutritionService nutrition;
    private WorkoutPlanService workouts;
    private ActivityRecordService activities;
    private HealthSafetyService safety;
    private HealthPlanningService service;

    @BeforeEach
    void setUp() {
        resolver = mock(BotUserResolver.class);
        profiles = mock(UserHealthProfileService.class);
        pantry = mock(PantryService.class);
        recipes = mock(RecipeService.class);
        nutrition = mock(NutritionService.class);
        workouts = mock(WorkoutPlanService.class);
        activities = mock(ActivityRecordService.class);
        safety = mock(HealthSafetyService.class);
        when(resolver.requireDatabaseUserId("wx-user")).thenReturn(1L);
        when(profiles.findByUserId(1L)).thenReturn(Optional.of(profile()));
        when(pantry.listByDatabaseUserId(1L)).thenReturn(PantryResult.list(List.of()));
        service = new HealthPlanningService(resolver, profiles,
                new EnergyInService(new com.example.ilinkbot.service.energy.HealthEnergyCalculator()), pantry, recipes, nutrition,
                new EnergyOutService(), workouts, activities, safety);
    }

    @Test
    void completesCombinedPlanWithoutWritingActualRecordsOrPantry() {
        RecipePlanResult meal = meal();
        WorkoutPlan workout = workout();
        when(recipes.generate(any(), any(), any())).thenReturn(meal);
        when(nutrition.calculate(any())).thenReturn(NutritionResult.success(
                new BigDecimal("550"), new BigDecimal("45"), new BigDecimal("18"),
                new BigDecimal("55"), new BigDecimal("8"), 1, List.of()));
        when(workouts.generate(any(), any())).thenReturn(workout);

        var result = service.plan("wx-user", request(false, false, "帮我安排今晚吃什么和练什么"));

        assertThat(result.success()).isTrue();
        assertThat(result.profile().goal()).isEqualTo("FAT_LOSS");
        assertThat(result.mealPlan()).isSameAs(meal);
        assertThat(result.workoutPlan()).isSameAs(workout);
        verify(workouts, never()).save(anyLong(), any());
        verify(activities, never()).record(anyLong(), any(), any(Double.class));
        verify(pantry, never()).update(anyLong(), any());
    }

    @Test
    void incompleteNutritionNeverQualifiesAndStopsOnDuplicateMenu() {
        when(recipes.generate(any(), any(), any())).thenReturn(meal());
        when(nutrition.calculate(any())).thenReturn(NutritionResult.partial(
                new BigDecimal("300"), 1, List.of(), List.of("未知菜"), List.of()));
        when(workouts.generate(any(), any())).thenReturn(workout());

        var result = service.plan("wx-user", request(false, false, "帮我安排今晚吃什么和练什么"));
        assertThat(result.nutrition().calculationComplete()).isFalse();
        assertThat(result.warnings()).anyMatch(value -> value.contains("不能判断"));
        verify(recipes).generate(any(), any(), org.mockito.ArgumentMatchers.isNull());
        verify(recipes).generate(any(), any(), org.mockito.ArgumentMatchers.notNull());
    }

    @Test
    void safetyBlockSkipsWorkoutModelAndExplicitSavePersistsOnlyFinalPlan() {
        when(recipes.generate(any(), any(), any())).thenReturn(meal());
        when(nutrition.calculate(any())).thenReturn(NutritionResult.success(
                new BigDecimal("550"), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1, List.of()));
        when(safety.shouldBlockWorkout(any())).thenReturn(true);

        var blocked = service.plan("wx-user", request(false, false, "我现在胸痛，帮我安排吃什么和练什么"));
        assertThat(blocked.workoutPlan().errorCode()).isEqualTo("HEALTH_SAFETY_BLOCKED");
        verify(workouts, never()).generate(any(), any());

        when(safety.shouldBlockWorkout(any())).thenReturn(false);
        when(workouts.generate(any(), any())).thenReturn(workout());
        when(workouts.save(anyLong(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        service.plan("wx-user", request(false, true, "帮我安排并保存运动计划"));
        verify(workouts).save(1L, workout());
        verify(activities, never()).record(anyLong(), any(), any(Double.class));
    }

    @Test
    void workoutLoopAdjustsDurationIntensityAndStopsAfterTwoAdjustments() {
        when(recipes.generate(any(), any(), any())).thenReturn(meal());
        when(nutrition.calculate(any())).thenReturn(NutritionResult.success(
                new BigDecimal("550"), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1, List.of()));
        when(workouts.generate(any(), any())).thenReturn(
                workout(50, "LOW", 245), workout(40, "HIGH", 245), workout(40, "LOW", 100));
        HealthPlanningRequest constrained = new HealthPlanningRequest(1, 40, null, List.of(), null, "LOW", null,
                null, List.of(), List.of(), false, false, "帮我安排今晚吃什么和练什么");

        var result = service.plan("wx-user", constrained);
        assertThat(result.adjustments()).hasSize(2);
        assertThat(result.adjustments().get(0)).contains("总时长");
        assertThat(result.adjustments().get(1)).contains("强度");
        verify(workouts, times(3)).generate(any(), any());
    }

    @Test
    void completedActivityPersistsOnlyWhenRequestExplicitlyEnablesIt() {
        when(recipes.generate(any(), any(), any())).thenReturn(meal());
        when(nutrition.calculate(any())).thenReturn(NutritionResult.success(
                new BigDecimal("550"), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1, List.of()));
        when(workouts.generate(any(), any())).thenReturn(workout());
        when(activities.record(anyLong(), any(), any(Double.class))).thenReturn(
                ActivityEnergyResult.success("RUNNING", "跑步", 25, null, 254.2));
        RecordActivityRequest completed = new RecordActivityRequest();
        completed.setType("RUNNING");
        completed.setDurationMinutes(25);
        completed.setIntensity("MODERATE");
        HealthPlanningRequest request = new HealthPlanningRequest(1, 40, null, List.of(), null, null, null,
                null, List.of(), List.of(completed), true, false, "记录我刚刚跑了25分钟并继续规划");

        var result = service.plan("wx-user", request);
        assertThat(result.completedActivityCalories()).isGreaterThan(0);
        verify(activities).record(1L, completed, 70.0);
    }

    @Test
    void healthPlanningUsesLocalCatalogShapeAndExcludesStaplesFromNutrition() {
        MenuItem item = new MenuItem();
        item.setName("番茄炒蛋");
        item.setType("荤菜");
        item.setIngredients(List.of(
                new PlannedIngredient("鸡蛋", new BigDecimal("150"), "g"),
                new PlannedIngredient("番茄", new BigDecimal("360"), "g"),
                new PlannedIngredient("食用油", new BigDecimal("15"), "ml"),
                new PlannedIngredient("盐", new BigDecimal("3"), "g")));
        when(recipes.generate(any(), any(), any())).thenReturn(RecipePlanResult.success(List.of(item), List.of()));
        when(nutrition.calculate(any())).thenReturn(NutritionResult.success(
                new BigDecimal("650"), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1, List.of()));
        when(workouts.generate(any(), any())).thenReturn(workout());
        org.mockito.ArgumentCaptor<UserRecipeRequest> recipeRequest =
                org.mockito.ArgumentCaptor.forClass(UserRecipeRequest.class);
        org.mockito.ArgumentCaptor<NutritionRequest> nutritionRequest =
                org.mockito.ArgumentCaptor.forClass(NutritionRequest.class);

        service.plan("wx-user", request(false, false,
                "我正在减脂，今天已经摄入900千卡，晚上有40分钟，帮我安排晚餐和运动"));

        verify(recipes, org.mockito.Mockito.atLeastOnce()).generate(recipeRequest.capture(), any(), any());
        assertThat(recipeRequest.getAllValues().getFirst().getDishRequirement()).contains("两荤一素", "目标热量");
        verify(nutrition, org.mockito.Mockito.atLeastOnce()).calculate(nutritionRequest.capture());
        assertThat(nutritionRequest.getAllValues().getFirst().ingredients()).extracting("name")
                .containsExactly("鸡蛋", "番茄");
    }

    private HealthPlanningRequest request(boolean persistActivities, boolean savePlan, String statement) {
        return new HealthPlanningRequest(1, 40, null, List.of(), null, null, null, null,
                List.of(), List.of(), persistActivities, savePlan, statement);
    }

    private UserHealthProfileRecord profile() {
        return new UserHealthProfileRecord(1, 1, 70.0, 175.0, 30, "MALE",
                "MODERATELY_ACTIVE", "FAT_LOSS", null, OffsetDateTime.now(), OffsetDateTime.now());
    }

    private RecipePlanResult meal() {
        MenuItem item = new MenuItem();
        item.setName("鸡胸肉西兰花");
        item.setType("荤菜");
        item.setIngredients(List.of(new PlannedIngredient("鸡胸肉", new BigDecimal("200"), "g"),
                new PlannedIngredient("西兰花", new BigDecimal("200"), "g")));
        return RecipePlanResult.success(List.of(item), List.of());
    }

    private WorkoutPlan workout() {
        return workout(40, "MODERATE", 245);
    }

    private WorkoutPlan workout(int minutes, String intensity, double calories) {
        return WorkoutPlan.success(null, 245.0, calories,
                List.of(new WorkoutPlan.WorkoutItem("STRENGTH", "力量训练", minutes, intensity, 4, 12, calories)));
    }
}
