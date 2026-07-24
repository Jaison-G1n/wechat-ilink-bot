package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserHealthProfileResult(
        boolean success,
        UserHealthStatus profile,
        List<String> warnings,
        String errorCode,
        String errorMessage
) {
    public UserHealthProfileResult {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static UserHealthProfileResult success(UserHealthStatus profile, List<String> warnings) {
        return new UserHealthProfileResult(true, profile, warnings, null, null);
    }

    public static UserHealthProfileResult failure(String code, String message) {
        return new UserHealthProfileResult(false, null, List.of(), code, message);
    }
}
