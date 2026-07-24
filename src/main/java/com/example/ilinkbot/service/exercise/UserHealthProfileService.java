package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.repository.UserHealthProfileRepository;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserHealthProfileService {

    private final UserHealthProfileRepository repository;

    @Transactional
    public UserHealthProfileRecord saveOrUpdate(long userId, Double weightKg, Double heightCm,
                                                  Integer age, String gender,
                                                  String activityLevel, String goal,
                                                  String dietaryRestrictions) {
        validate(weightKg, heightCm, age, gender, activityLevel, goal);
        UserHealthProfileRecord record = new UserHealthProfileRecord(
                0L, userId, weightKg, heightCm, age, gender,
                activityLevel, goal, dietaryRestrictions, OffsetDateTime.now(), OffsetDateTime.now()
        );
        UserHealthProfileRecord saved = repository.upsert(record);
        log.info("User health profile saved/updated userHash={} fieldsPresent={}",
                Integer.toHexString(Long.hashCode(userId)), presentFieldCount(saved));
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<UserHealthProfileRecord> findByUserId(long userId) {
        return repository.findByUserId(userId);
    }

    @Transactional(readOnly = true)
    public double getWeightKg(long userId) {
        return repository.findByUserId(userId)
                .map(UserHealthProfileRecord::weightKg)
                .filter(weight -> weight != null && weight > 0)
                .orElseThrow(() -> new IllegalStateException(
                        "User health profile weight is unavailable"));
    }

    private void validate(Double weightKg, Double heightCm, Integer age, String gender,
                          String activityLevel, String goal) {
        if (weightKg != null && (weightKg <= 0 || weightKg > 500)) {
            throw new IllegalArgumentException("INVALID_WEIGHT");
        }
        if (heightCm != null && (heightCm <= 0 || heightCm > 300)) {
            throw new IllegalArgumentException("INVALID_HEIGHT");
        }
        if (age != null && (age < 0 || age > 120)) {
            throw new IllegalArgumentException("INVALID_AGE");
        }
        if (gender != null && !java.util.Set.of("MALE", "FEMALE").contains(gender)) {
            throw new IllegalArgumentException("INVALID_SEX");
        }
        if (activityLevel != null && !java.util.Set.of(
                "SEDENTARY", "LIGHTLY_ACTIVE", "MODERATELY_ACTIVE", "VERY_ACTIVE", "EXTRA_ACTIVE")
                .contains(activityLevel)) {
            throw new IllegalArgumentException("INVALID_ACTIVITY_LEVEL");
        }
        if (goal != null && !java.util.Set.of("FAT_LOSS", "MAINTENANCE", "MUSCLE_GAIN", "WEIGHT_GAIN")
                .contains(goal)) {
            throw new IllegalArgumentException("INVALID_GOAL");
        }
    }

    private int presentFieldCount(UserHealthProfileRecord record) {
        int count = 0;
        if (record.weightKg() != null) count++;
        if (record.heightCm() != null) count++;
        if (record.age() != null) count++;
        if (record.gender() != null) count++;
        if (record.activityLevel() != null) count++;
        if (record.goal() != null) count++;
        if (record.dietaryRestrictions() != null) count++;
        return count;
    }
}
