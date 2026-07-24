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
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityRecordService {

    private static final DateTimeFormatter ISO_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private static final Map<String, Double> MET_VALUES = Map.of(
            "RUNNING", 8.3,
            "WALKING", 3.5,
            "CYCLING", 7.5,
            "SWIMMING", 8.0,
            "STRENGTH", 5.0
    );

    private static final Map<String, Map<String, Double>> INTENSITY_ADJUSTMENTS = Map.of(
            "STRENGTH", Map.of("LOW", 3.0, "MEDIUM", 5.0, "HIGH", 8.0)
    );

    private static final Map<String, String> TYPE_NAMES = Map.of(
            "RUNNING", "跑步",
            "WALKING", "散步",
            "CYCLING", "骑行",
            "SWIMMING", "游泳",
            "STRENGTH", "力量训练"
    );

    private final ActivityRecordRepository recordRepository;
    private final ExerciseEnergyLedgerRepository ledgerRepository;
    private final UserHealthProfileService healthProfileService;

    @Transactional
    public ActivityEnergyResult record(RecordActivityRequest request, double weightKg) {
        if (request == null || request.getType() == null) {
            return ActivityEnergyResult.failure("INVALID_REQUEST", "activity type is required");
        }
String exerciseType = request.getType().toUpperCase().trim();
        String exerciseName = request.getName();
        if (exerciseName == null || exerciseName.isBlank()) {
            exerciseName = TYPE_NAMES.getOrDefault(exerciseType, exerciseType);
        }
        String intensity = request.getIntensity() != null ? request.getIntensity().toUpperCase().trim() : "MEDIUM";
        int duration = request.getDurationMinutes() != null && request.getDurationMinutes() > 0 ? request.getDurationMinutes() : 30;

        double met = resolveMet(exerciseType, intensity);
        double hours = duration / 60.0;
        double actualCalories = met * weightKg * hours;
        actualCalories = Math.round(actualCalories * 10.0) / 10.0;

        String exerciseTime = request.getExerciseTime();
        if (exerciseTime == null || exerciseTime.isBlank()) {
            exerciseTime = LocalDateTime.now().atOffset(ZoneOffset.ofHours(8))
                    .format(ISO_FORMATTER);
        }

        String recordDate = exerciseTime.substring(0, 10);

        ActivityRecordRecord record = new ActivityRecordRecord(
                0L, request.getUserId(), null, exerciseType, exerciseName,
                duration, request.getDistanceKm(), intensity,
                actualCalories, exerciseTime, null, OffsetDateTime.now());

        ActivityRecordRecord saved = recordRepository.insert(record);

        // Write ledger entry
        ledgerRepository.insert(new ExerciseEnergyLedgerRecord(
                0L, request.getUserId(), recordDate, "ACTUAL", actualCalories,
                "OUT", "ACTIVITY_RECORD", saved.id(),
                exerciseName + duration + "分钟",
                OffsetDateTime.now()));

        log.info("Activity recorded userId={} type={} duration={}min calories={}kcal",
                request.getUserId(), exerciseType, duration, actualCalories);

        return ActivityEnergyResult.success(request.getUserId(), exerciseType, exerciseName,
                duration, request.getDistanceKm(), actualCalories);
    }

    private double resolveMet(String type, String intensity) {
        Map<String, Double> adjustments = INTENSITY_ADJUSTMENTS.get(type);
        if (adjustments != null) {
            return adjustments.getOrDefault(intensity, adjustments.get("MEDIUM"));
        }
        return MET_VALUES.getOrDefault(type, 4.0);
    }
}
