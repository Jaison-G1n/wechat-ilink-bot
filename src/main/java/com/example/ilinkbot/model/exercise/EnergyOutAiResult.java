package com.example.ilinkbot.model.exercise;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EnergyOutAiResult {
    private Double plannedExerciseCalories;
    private Double minCalories;
    private Double maxCalories;
    private String calculationReason;
}
