package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExerciseSummaryResult(
    boolean success,
    Long userId,
    String date,
    Double plannedCalories,
    Double actualCalories,
    Double differenceCalories,
    Double completionRate,
    String message,
    String errorCode,
    String errorMessage
) {
    public static ExerciseSummaryResult success(Long userId, String date,
                                                 double planned, double actual,
                                                 double diff, double rate) {
        String msg = rate >= 100
                ? "\u5df2\u5b8c\u6210\u4eca\u65e5\u8fd0\u52a8\u76ee\u6807"
                : String.format("\u4eca\u5929\u5b8c\u6210\u7ea6%.0f%%\u7684\u8fd0\u52a8\u76ee\u6807", rate);
        return new ExerciseSummaryResult(true, userId, date, planned, actual, diff, rate, msg, null, null);
    }

    public static ExerciseSummaryResult failure(String errorCode, String errorMessage) {
        return new ExerciseSummaryResult(false, null, null, null, null, null, null, null, errorCode, errorMessage);
    }
}
