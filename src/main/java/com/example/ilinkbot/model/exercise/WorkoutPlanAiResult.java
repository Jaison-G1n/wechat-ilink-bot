package com.example.ilinkbot.model.exercise;

import java.util.List;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WorkoutPlanAiResult {
    private List<AiWorkoutItem> workouts;
    private Double totalEstimatedCalories;

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class AiWorkoutItem {
        private String exerciseType;
        private String exerciseName;
        private Integer durationMinutes;
        private String intensity;
        private Double estimatedCalories;
        private Integer sets;
        private Integer repetitions;
        private String reason;
    }
}
