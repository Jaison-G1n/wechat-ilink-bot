package com.example.ilinkbot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.ExerciseSummaryResult;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import com.example.ilinkbot.service.exercise.ExerciseSummaryService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.example.ilinkbot.tools.health.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

class HealthToolDelegationTests {
    private final ToolContext context = new ToolContext(Map.of("userId", "wx-user"));
    private BotUserResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = mock(BotUserResolver.class);
        when(resolver.requireDatabaseUserId(context)).thenReturn(7L);
    }

    @Test
    void profileAndPantryToolsUseTrustedResolvedIdentity() {
        UserHealthProfileService profiles = mock(UserHealthProfileService.class);
        when(profiles.findByUserId(7L)).thenReturn(Optional.of(profile()));
        assertThat(new HealthProfileTool(profiles, resolver).getUserHealthProfile(context).success()).isTrue();

        PantryService pantry = mock(PantryService.class);
        when(pantry.listByDatabaseUserId(7L)).thenReturn(PantryResult.list(List.of()));
        assertThat(new PantryTool(pantry, resolver).getPantryItems(context).success()).isTrue();
        verify(pantry).listByDatabaseUserId(7L);
    }

    @Test
    void recipeAndWorkoutToolsDelegateWithoutCrossCallingTools() {
        RecipeService recipes = mock(RecipeService.class);
        PantryService pantry = mock(PantryService.class);
        when(pantry.listByDatabaseUserId(7L)).thenReturn(PantryResult.list(List.of()));
        when(recipes.generate(any(), any(), any())).thenReturn(RecipePlanResult.success(List.of(), List.of()));
        UserRecipeRequest recipeRequest = new UserRecipeRequest();
        recipeRequest.setPeopleCount(1);
        assertThat(new RecipeTool(recipes, pantry, resolver).generateRecipe(recipeRequest, context).success()).isTrue();

        WorkoutPlanService workoutService = mock(WorkoutPlanService.class);
        WorkoutPlan plan = WorkoutPlan.success(null, 200, 195, List.of(
                new WorkoutPlan.WorkoutItem("WALKING", "快走", 30, "MODERATE", null, null, 195.0)));
        when(workoutService.generate(any())).thenReturn(plan);
        when(workoutService.save(7L, plan)).thenReturn(plan);
        WorkoutPlanRequest workoutRequest = new WorkoutPlanRequest();
        assertThat(new WorkoutPlanTool(workoutService, resolver)
                .generateWorkoutPlan(workoutRequest, true, context).success()).isTrue();
        verify(workoutService).save(7L, plan);
    }

    @Test
    void activityAndSummaryToolsReturnStructuredResults() {
        UserHealthProfileService profiles = mock(UserHealthProfileService.class);
        when(profiles.findByUserId(7L)).thenReturn(Optional.of(profile()));
        ActivityRecordService activityService = mock(ActivityRecordService.class);
        when(activityService.record(anyLong(), any(), any(Double.class))).thenReturn(
                ActivityEnergyResult.success("RUNNING", "跑步", 25, null, 200));
        RecordActivityRequest request = new RecordActivityRequest();
        request.setType("RUNNING");
        request.setDurationMinutes(25);
        request.setIntensity("MODERATE");
        assertThat(new ActivityRecordTool(activityService, profiles, resolver)
                .recordActivity(request, context).success()).isTrue();

        ExerciseSummaryService summaryService = mock(ExerciseSummaryService.class);
        when(summaryService.getDailySummary(7L, LocalDate.now())).thenReturn(
                ExerciseSummaryResult.success(LocalDate.now().toString(), 200, 150, -50, 75));
        assertThat(new ExerciseSummaryTool(summaryService, resolver).getExerciseSummary(context).success()).isTrue();
    }

    @Test
    void energyOutToolUsesDeterministicService() {
        var result = new EnergyOutTool(new EnergyOutService())
                .estimateExerciseEnergy("RUNNING", "MODERATE", 70.0, 30);
        assertThat(result.estimatedCaloriesBurned()).isEqualTo(305.0);
    }

    private UserHealthProfileRecord profile() {
        return new UserHealthProfileRecord(1, 7, 70.0, 175.0, 30, "MALE",
                "MODERATELY_ACTIVE", "FAT_LOSS", null, OffsetDateTime.now(), OffsetDateTime.now());
    }
}
