package com.example.ilinkbot.service.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.ExerciseEnergyLedgerRecord;
import com.example.ilinkbot.db.model.WorkoutPlanRecord;
import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.db.repository.WorkoutPlanItemRepository;
import com.example.ilinkbot.db.repository.WorkoutPlanRepository;
import com.example.ilinkbot.model.exercise.WorkoutPlanAiResult;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class WorkoutPlanServiceTests {
    @Test
    void candidateIsInMemoryAndExplicitSaveCreatesOnlyPlannedData() {
        WorkoutPlanRepository plans = mock(WorkoutPlanRepository.class);
        WorkoutPlanItemRepository items = mock(WorkoutPlanItemRepository.class);
        ExerciseEnergyLedgerRepository ledger = mock(ExerciseEnergyLedgerRepository.class);
        ExerciseAiService ai = mock(ExerciseAiService.class);
        when(ai.generatePlan(any(), any())).thenReturn(aiResult());
        WorkoutPlanService service = new WorkoutPlanService(plans, items, ledger, ai, new EnergyOutService());

        var candidate = service.generate(request());
        assertThat(candidate.success()).isTrue();
        assertThat(candidate.planId()).isNull();
        assertThat(candidate.totalEstimatedCalories()).isEqualTo(305.0);
        verifyNoInteractions(plans, items, ledger);

        when(plans.insert(eq(7L), eq(305.0), eq(305.0), any(), eq("PLANNED"))).thenReturn(
                new WorkoutPlanRecord(9, 7, 305, 305.0, "2026-07-24", "PLANNED", null,
                        OffsetDateTime.now(), OffsetDateTime.now()));
        when(items.batchInsert(eq(9L), anyList())).thenReturn(List.of());
        var saved = service.save(7L, candidate);
        assertThat(saved.planId()).isEqualTo(9L);
        verify(plans).insert(eq(7L), eq(305.0), eq(305.0), any(), eq("PLANNED"));
        ArgumentCaptor<ExerciseEnergyLedgerRecord> ledgerEntry = ArgumentCaptor.forClass(ExerciseEnergyLedgerRecord.class);
        verify(ledger).insert(ledgerEntry.capture());
        assertThat(ledgerEntry.getValue().entryType()).isEqualTo("PLANNED");
        assertThat(ledgerEntry.getValue().sourceType()).isEqualTo("WORKOUT_PLAN");
    }

    private WorkoutPlanRequest request() {
        WorkoutPlanRequest request = new WorkoutPlanRequest();
        request.setTargetCalories(305.0);
        request.setWeightKg(70.0);
        request.setGoal("FAT_LOSS");
        request.setAvailableMinutes(30);
        return request;
    }

    private WorkoutPlanAiResult aiResult() {
        WorkoutPlanAiResult.AiWorkoutItem item = new WorkoutPlanAiResult.AiWorkoutItem();
        item.setExerciseType("RUNNING");
        item.setExerciseName("慢跑");
        item.setDurationMinutes(30);
        item.setIntensity("MODERATE");
        WorkoutPlanAiResult result = new WorkoutPlanAiResult();
        result.setWorkouts(List.of(item));
        return result;
    }
}
