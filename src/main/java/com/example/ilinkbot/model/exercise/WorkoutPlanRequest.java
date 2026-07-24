package com.example.ilinkbot.model.exercise;

import java.util.List;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WorkoutPlanRequest {
    private Double targetCalories;
    private Double weightKg;
    private String goal;
    private List<String> exercisePreference;
    private Integer availableMinutes;
    private List<String> equipment;
    private String location;
    private String maxIntensity;
}
