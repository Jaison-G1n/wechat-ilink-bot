package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.repository.WorkoutPlanRepository;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.ExerciseSummaryResult;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlan.WorkoutItem;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import com.example.ilinkbot.service.exercise.ExerciseSummaryService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.health.HealthSafetyService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkoutPlanningSkillTests {

    private final WorkoutPlanService workoutPlanService = mock(WorkoutPlanService.class);
    private final WorkoutPlanRepository workoutPlanRepository = mock(WorkoutPlanRepository.class);
    private final EnergyOutService energyOutService = mock(EnergyOutService.class);
    private final UserHealthProfileService profileService = mock(UserHealthProfileService.class);
    private final ActivityRecordService activityRecordService = mock(ActivityRecordService.class);
    private final ExerciseSummaryService exerciseSummaryService = mock(ExerciseSummaryService.class);
    private final HealthSafetyService safetyService = mock(HealthSafetyService.class);
    private final ClockProvider clock = new ClockProvider();
    private final WorkoutPlanningSkill skill = new WorkoutPlanningSkill(
            workoutPlanService, workoutPlanRepository, energyOutService, profileService,
            activityRecordService, exerciseSummaryService, safetyService, clock);
    private RequestContext context;

    @BeforeEach
    void setUp() {
        context = new RequestContext("u1", 1L, "conv1", "WECHAT", "bot", "zh-CN", "Asia/Shanghai",
                "req", "trc", "我刚跑完5公里", Instant.now(), true, List.of(), List.of(), null);
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        when(profileService.getWeightKg(1L)).thenReturn(70.0);
        when(safetyService.shouldBlockWorkout(any())).thenReturn(false);
    }

    @Test
    void prepareToRunOnlyGeneratesAndNeverRecords() {
        SkillResult<?> result = skill.handle(context, session("GENERATE_PLAN"),
                new WorkoutPlanningSkill.WorkoutParameters("RUNNING", null, 5.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        assertThat(result.missingFields()).extracting(field -> field.field()).contains("durationMinutes");
        verify(activityRecordService, never()).record(any(Long.class), any(), any(Double.class));
        verify(workoutPlanService, never()).save(any(Long.class), any());
    }

    @Test
    void generatesPlanWithDurationWithoutWritingRecords() {
        when(energyOutService.calculate(any(), eq(30))).thenReturn(EnergyOutResult.success(300, 270, 330, "calc"));
        when(workoutPlanService.generate(any(WorkoutPlanRequest.class))).thenReturn(WorkoutPlan.success(
                null, 300, 280, List.of(new WorkoutItem("RUNNING", "慢跑", 30, "MEDIUM", null, null, 280.0))));
        SkillResult<?> result = skill.handle(context, session("GENERATE_PLAN"),
                new WorkoutPlanningSkill.WorkoutParameters("RUNNING", 30, 5.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(result.userMessage()).contains("未写入运动记录");
        verify(workoutPlanService, never()).save(any(Long.class), any());
        verify(activityRecordService, never()).record(any(Long.class), any(), any(Double.class));
    }

    @Test
    void recordCompletionRequiresConfirmationAndWritesExactlyOnce() {
        SkillResult<?> result = skill.handle(context, session("RECORD_COMPLETION"),
                new WorkoutPlanningSkill.WorkoutParameters("RUNNING", 30, 5.0, null));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        ActionPreview preview = result.preview();
        assertThat(preview.summary()).contains("RUNNING");

        when(activityRecordService.record(1L, new com.example.ilinkbot.model.exercise.RecordActivityRequest(), 70.0))
                .thenReturn(ActivityEnergyResult.success("RUNNING", "跑步", 30, 5.0, 280.0));
        when(activityRecordService.record(eq(1L), any(), eq(70.0)))
                .thenReturn(ActivityEnergyResult.success("RUNNING", "跑步", 30, 5.0, 280.0));
        SkillResult<?> executed = skill.executeConfirmed(context, session("RECORD_COMPLETION"),
                new WorkoutPlanningSkill.WorkoutParameters("RUNNING", 30, 5.0, null));
        assertThat(executed.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(activityRecordService).record(eq(1L), any(), eq(70.0));
    }

    @Test
    void viewSummaryUsesExerciseSummaryService() {
        when(exerciseSummaryService.getDailySummary(1L, java.time.LocalDate.now(clock.clock())))
                .thenReturn(ExerciseSummaryResult.success("2026-08-03", 300, 280, 20, 93.0));
        SkillResult<?> result = skill.handle(context, session("VIEW_SUMMARY"),
                new WorkoutPlanningSkill.WorkoutParameters(null, null, null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(result.userMessage()).contains("完成率");
    }

    private UserHealthProfileRecord profile() {
        return new UserHealthProfileRecord(1L, 1L, 70.0, 175.0, 30, "MALE", "MODERATELY_ACTIVE",
                "MAINTENANCE", null, OffsetDateTime.now(), OffsetDateTime.now());
    }

    private SkillSession session(String action) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "WORKOUT_PLANNING", 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(), null, "topic", Map.of(),
                null, null, 1, now.plusSeconds(3600), now, now, 0);
    }
}
