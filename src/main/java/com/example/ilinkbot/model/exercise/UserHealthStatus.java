package com.example.ilinkbot.model.exercise;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class UserHealthStatus {
    private Long userId;
private Integer ageYears;
private String sex;             // "MALE" / "FEMALE"
    private Double heightCm;
    private Double weightKg;
private String activityLevel;   // "SEDENTARY" / "LIGHTLY_ACTIVE" / "MODERATELY_ACTIVE" / "VERY_ACTIVE" / "EXTREMELY_ACTIVE"
private String goal;            // "FAT_LOSS" / "MAINTAIN" / "MUSCLE_GAIN"
}
