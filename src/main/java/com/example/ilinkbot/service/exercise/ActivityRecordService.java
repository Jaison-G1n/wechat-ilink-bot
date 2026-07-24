package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.db.model.ActivityRecordRecord;
import com.example.ilinkbot.db.model.ExerciseEnergyLedgerRecord;
import com.example.ilinkbot.db.repository.ActivityRecordRepository;
import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityRecordService {

    private static final DateTimeFormatter ISO_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private static final java.util.Map<String, String> TYPE_NAMES = java.util.Map.of(
            "RUNNING", "跑步",
            "WALKING", "散步",
            "CYCLING", "骑行",
            "SWIMMING", "游泳",
            "STRENGTH", "力量训练"
    );

    private final ActivityRecordRepository recordRepository;
    private final ExerciseEnergyLedgerRepository ledgerRepository;
    private final EnergyOutService energyOutService;

    @Transactional
    public ActivityEnergyResult record(long userId, RecordActivityRequest request, double weightKg) {
        if (request == null || request.getType() == null) {
            return ActivityEnergyResult.failure("INVALID_REQUEST", "activity type is required");
        }
        if (request.getDurationMinutes() == null || request.getDurationMinutes() <= 0) {
            return ActivityEnergyResult.failure("INSUFFICIENT_DATA", "durationMinutes is required for an actual activity");
        }
        if (request.getIntensity() == null || request.getIntensity().isBlank()) {
            return ActivityEnergyResult.failure("INSUFFICIENT_DATA", "intensity is required for an actual activity");
        }
        String exerciseType = request.getType().toUpperCase().trim();
        String exerciseName = request.getName();
        if (exerciseName == null || exerciseName.isBlank()) {
            exerciseName = TYPE_NAMES.getOrDefault(exerciseType, exerciseType);
        }
        String intensity = request.getIntensity().toUpperCase().trim();
        int duration = request.getDurationMinutes();

        var estimate = energyOutService.estimate(exerciseType, intensity, weightKg, duration);
        if (!estimate.success()) {
            return ActivityEnergyResult.failure(estimate.errorCode(), estimate.errorMessage());
        }
        intensity = estimate.intensity();
        double actualCalories = estimate.estimatedCaloriesBurned();

        String exerciseTime = request.getExerciseTime();
        if (exerciseTime == null || exerciseTime.isBlank()) {
            exerciseTime = LocalDateTime.now().atOffset(ZoneOffset.ofHours(8))
                    .format(ISO_FORMATTER);
        }

        String recordDate = exerciseTime.substring(0, 10);

        ActivityRecordRecord record = new ActivityRecordRecord(
                0L, userId, null, exerciseType, exerciseName,
                duration, request.getDistanceKm(), intensity,
                actualCalories, exerciseTime, null, OffsetDateTime.now());

        ActivityRecordRecord saved = recordRepository.insert(record);

        // Write ledger entry
        ledgerRepository.insert(new ExerciseEnergyLedgerRecord(
                0L, userId, recordDate, "ACTUAL", actualCalories,
                "OUT", "ACTIVITY_RECORD", saved.id(),
                exerciseName + duration + "分钟",
                OffsetDateTime.now()));

        log.info("Activity recorded userHash={} type={} duration={}min calories={}kcal",
                Integer.toHexString(Long.hashCode(userId)), exerciseType, duration, actualCalories);

        return ActivityEnergyResult.success(exerciseType, exerciseName,
                duration, request.getDistanceKm(), actualCalories);
    }
}
