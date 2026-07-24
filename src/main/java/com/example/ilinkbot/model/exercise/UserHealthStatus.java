package com.example.ilinkbot.model.exercise;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class UserHealthStatus {
    private Integer ageYears;
    private String sex;
    private Double heightCm;
    private Double weightKg;
    private String activityLevel;
    private String goal;
    private String dietaryRestrictions;
}
