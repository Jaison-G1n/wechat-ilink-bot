package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.db.model.ExerciseEnergyLedgerRecord;
import com.example.ilinkbot.db.model.WorkoutPlanItemRecord;
import com.example.ilinkbot.db.model.WorkoutPlanRecord;
import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.db.repository.WorkoutPlanItemRepository;
import com.example.ilinkbot.db.repository.WorkoutPlanRepository;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlan.WorkoutItem;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.model.exercise.WorkoutPlanAiResult;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkoutPlanService {

    private final WorkoutPlanRepository planRepository;
    private final WorkoutPlanItemRepository planItemRepository;
    private final ExerciseEnergyLedgerRepository ledgerRepository;
    private final ExerciseAiService exerciseAiService;

    @Transactional
    public WorkoutPlan generate(WorkoutPlanRequest request) {
        if (request == null || request.getTargetCalories() == null || request.getTargetCalories() <= 0) {
            return WorkoutPlan.failure("INVALID_TARGET", "targetCalories must be positive");
        }
        if (request.getWeightKg() == null || request.getWeightKg() <= 0) {
            return WorkoutPlan.failure("INVALID_WEIGHT", "weightKg is required and must be positive");
        }

        double targetCalories = request.getTargetCalories();

        // Call LLM to generate workout plan
        WorkoutPlanAiResult aiResult = exerciseAiService.generatePlan(request);
        List<WorkoutPlanAiResult.AiWorkoutItem> aiWorkouts = aiResult.getWorkouts();
        if (aiWorkouts == null || aiWorkouts.isEmpty()) {
            return WorkoutPlan.failure("PLAN_GENERATION_FAILED", "failed to generate workout plan");
        }

        List<WorkoutItem> workoutItems = new ArrayList<>();
        List<WorkoutPlanItemRecord> itemRecords = new ArrayList<>();
        double totalEstimated = aiResult.getTotalEstimatedCalories() != null
                ? aiResult.getTotalEstimatedCalories()
                : aiWorkouts.stream().mapToDouble(w -> w.getEstimatedCalories() != null ? w.getEstimatedCalories() : 0.0).sum();
        int sortOrder = 0;

        for (WorkoutPlanAiResult.AiWorkoutItem aiItem : aiWorkouts) {
            double itemCalories = aiItem.getEstimatedCalories() != null ? aiItem.getEstimatedCalories() : 0.0;
            int duration = aiItem.getDurationMinutes() != null ? aiItem.getDurationMinutes() : 30;
            String intensity = aiItem.getIntensity() != null ? aiItem.getIntensity() : "MEDIUM";
            String type = aiItem.getExerciseType() != null ? aiItem.getExerciseType() : "RUNNING";
            String name = aiItem.getExerciseName() != null ? aiItem.getExerciseName() : type;

            workoutItems.add(new WorkoutItem(type, name, duration, intensity, itemCalories));
            itemRecords.add(new WorkoutPlanItemRecord(
                    0L, 0L, type, name, duration, intensity, itemCalories, sortOrder++, OffsetDateTime.now()));
        }

        String today = LocalDate.now().toString();
        WorkoutPlanRecord planRecord = planRepository.insert(
                request.getUserId(), targetCalories, totalEstimated, today);

        List<WorkoutPlanItemRecord> savedItems = planItemRepository.batchInsert(planRecord.id(), itemRecords);

        ledgerRepository.insert(new ExerciseEnergyLedgerRecord(
                0L, request.getUserId(), today, "PLANNED", totalEstimated,
                "OUT", "WORKOUT_PLAN", planRecord.id(),
                "运动计划：共" + savedItems.size() + "项运动",
                OffsetDateTime.now()));

        log.info("WorkoutPlan AI-generated userId={} targetCalories={} totalEstimated={} items={}",
                request.getUserId(), targetCalories, totalEstimated, savedItems.size());

        return WorkoutPlan.success(planRecord.id(), targetCalories, totalEstimated, workoutItems);
    }
}
