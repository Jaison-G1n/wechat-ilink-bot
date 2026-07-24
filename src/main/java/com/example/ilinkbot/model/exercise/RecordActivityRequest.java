package com.example.ilinkbot.model.exercise;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RecordActivityRequest {
    private Long userId;
    private String type;             // "RUNNING" / "WALKING" / "CYCLING" / "SWIMMING" / "STRENGTH"
    private String name;
    private Integer durationMinutes;
    private Double distanceKm;       // 可选
    private String intensity;        // 可选 "LOW" / "MEDIUM" / "HIGH"
    private String exerciseTime;     // 可选 ISO-8601
}
