package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.db.model.ExerciseEnergyLedgerRecord;
import com.example.ilinkbot.db.model.WorkoutPlanItemRecord;
import com.example.ilinkbot.db.model.WorkoutPlanRecord;
import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.db.repository.WorkoutPlanItemRepository;
import com.example.ilinkbot.db.repository.WorkoutPlanRepository;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlan.WorkoutItem;
import com.example.ilinkbot.model.exercise.WorkoutPlanAiResult;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class WorkoutPlanService {

    private final WorkoutPlanRepository planRepository;
    private final WorkoutPlanItemRepository planItemRepository;
    private final ExerciseEnergyLedgerRepository ledgerRepository;
    private final ExerciseAiService exerciseAiService;
    private final EnergyOutService energyOutService;

    /** Generates an in-memory candidate and never writes it to the database. */
    public WorkoutPlan generate(WorkoutPlanRequest request) {
        return generate(request, null);
    }

    public WorkoutPlan generate(WorkoutPlanRequest request, String feedback) {
        String validationError = validateRequest(request);
        if (validationError != null) {
            return WorkoutPlan.failure("INVALID_REQUEST", validationError);
        }
        WorkoutPlanAiResult aiResult;
        try {
            aiResult = exerciseAiService.generatePlan(request, feedback);
        } catch (RuntimeException exception) {
            return WorkoutPlan.failure("PLAN_GENERATION_FAILED", "运动候选生成失败");
        }
        if (aiResult == null || aiResult.getWorkouts() == null || aiResult.getWorkouts().isEmpty()) {
            return WorkoutPlan.failure("PLAN_GENERATION_FAILED", "运动候选为空");
        }

        List<WorkoutItem> items = new ArrayList<>();
        double total = 0;
        for (WorkoutPlanAiResult.AiWorkoutItem item : aiResult.getWorkouts()) {
            var estimate = energyOutService.estimate(
                    item.getExerciseType(), item.getIntensity(), request.getWeightKg(), item.getDurationMinutes());
            if (!estimate.success()) {
                return WorkoutPlan.failure(estimate.errorCode(), estimate.errorMessage());
            }
            total += estimate.estimatedCaloriesBurned();
            items.add(new WorkoutItem(
                    estimate.exerciseType(),
                    StringUtils.hasText(item.getExerciseName()) ? item.getExerciseName().trim() : estimate.exerciseType(),
                    estimate.durationMinutes(),
                    estimate.intensity(),
                    item.getSets(),
                    item.getRepetitions(),
                    estimate.estimatedCaloriesBurned()
            ));
        }
        total = Math.round(total * 10.0) / 10.0;
        return WorkoutPlan.success(null, request.getTargetCalories(), total, items);
    }

    /** Persists exactly one selected plan and a PLANNED ledger entry. */
    @Transactional
    public WorkoutPlan save(long userId, WorkoutPlan candidate) {
        if (candidate == null || !candidate.success() || candidate.workouts() == null || candidate.workouts().isEmpty()) {
            return WorkoutPlan.failure("INVALID_PLAN", "only a successful plan can be saved");
        }
        String today = LocalDate.now().toString();
        WorkoutPlanRecord plan = planRepository.insert(
                userId, candidate.targetCalories(), candidate.totalEstimatedCalories(), today, "PLANNED");
        List<WorkoutPlanItemRecord> records = new ArrayList<>();
        int order = 0;
        for (WorkoutItem item : candidate.workouts()) {
            records.add(new WorkoutPlanItemRecord(
                    0, plan.id(), item.type(), item.name(), item.durationMinutes(), item.intensity(),
                    item.sets(), item.repetitions(), item.estimatedCaloriesBurned(), order++, OffsetDateTime.now()));
        }
        planItemRepository.batchInsert(plan.id(), records);
        ledgerRepository.insert(new ExerciseEnergyLedgerRecord(
                0, userId, today, "PLANNED", candidate.totalEstimatedCalories(), "OUT",
                "WORKOUT_PLAN", plan.id(), "计划运动", OffsetDateTime.now()));
        return WorkoutPlan.success(plan.id(), candidate.targetCalories(),
                candidate.totalEstimatedCalories(), candidate.workouts());
    }

    private String validateRequest(WorkoutPlanRequest request) {
        if (request == null) return "request is required";
        if (request.getTargetCalories() == null || request.getTargetCalories() <= 0) return "targetCalories must be positive";
        if (request.getWeightKg() == null || request.getWeightKg() <= 0) return "weightKg must be positive";
        if (request.getAvailableMinutes() == null || request.getAvailableMinutes() <= 0) return "availableMinutes must be positive";
        if (!StringUtils.hasText(request.getGoal())) return "goal is required";
        return null;
    }
}
