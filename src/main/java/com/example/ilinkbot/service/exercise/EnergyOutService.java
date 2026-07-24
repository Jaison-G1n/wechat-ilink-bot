package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EnergyOutService {

    private final ExerciseAiService exerciseAiService;

    public EnergyOutResult calculate(UserHealthStatus status) {
        if (status == null || status.getWeightKg() == null || status.getWeightKg() <= 0) {
            return EnergyOutResult.failure("INVALID_WEIGHT", "user weight is required and must be positive");
        }
        if (status.getSex() == null || status.getSex().isBlank()) {
            return EnergyOutResult.failure("INVALID_SEX", "user sex is required (MALE/FEMALE)");
        }
        if (status.getActivityLevel() == null || status.getActivityLevel().isBlank()) {
            return EnergyOutResult.failure("INVALID_ACTIVITY_LEVEL", "activity level is required");
        }
        if (status.getGoal() == null || status.getGoal().isBlank()) {
            return EnergyOutResult.failure("INVALID_GOAL", "goal is required (FAT_LOSS/MAINTAIN/MUSCLE_GAIN)");
        }
        return exerciseAiService.calculateEnergy(status);
    }
}
