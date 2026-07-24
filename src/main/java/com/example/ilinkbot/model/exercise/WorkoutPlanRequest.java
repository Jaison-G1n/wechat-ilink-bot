package com.example.ilinkbot.model.exercise;

import java.util.List;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WorkoutPlanRequest {
    private Long userId;
    private Double targetCalories;
    private Double weightKg;
    private String goal;                    // "LOSE_WEIGHT" / "MAINTAIN" / "BUILD_MUSCLE"
    private List<String> exercisePreference; // 偏好运动，如 ["RUNNING", "STRENGTH"]
}
