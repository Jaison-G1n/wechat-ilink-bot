package com.example.ilinkbot.service.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import org.junit.jupiter.api.Test;

class EnergyOutServiceTests {
    private final EnergyOutService service = new EnergyOutService();

    @Test
    void appliesFixedMetFormulaAndHalfUpRounding() {
        var result = service.estimate("RUNNING", "MODERATE", 70.0, 30);
        assertThat(result.success()).isTrue();
        assertThat(result.estimatedCaloriesBurned()).isEqualTo(305.0);
        assertThat(result.minCalories()).isEqualTo(259.3);
        assertThat(result.maxCalories()).isEqualTo(350.8);
    }

    @Test
    void requiresExplicitAvailableMinutes() {
        UserHealthStatus status = new UserHealthStatus();
        status.setWeightKg(70.0);
        status.setSex("MALE");
        status.setActivityLevel("MODERATELY_ACTIVE");
        status.setGoal("FAT_LOSS");
        assertThat(service.calculate(status, null).errorCode()).isEqualTo("INVALID_DURATION");
    }
}

