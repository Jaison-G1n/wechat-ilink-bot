package com.example.ilinkbot.model.health;

import java.util.List;

public record HealthPlanningParseResult(
        boolean success,
        boolean complete,
        HealthPlanningRequest request,
        List<String> missingFields,
        List<String> warnings,
        String errorCode,
        String errorMessage
) {
    public HealthPlanningParseResult {
        missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}

