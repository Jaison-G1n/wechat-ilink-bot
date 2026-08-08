package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExerciseSummaryResult(
    boolean success,
    String date,
    Double plannedCalories,
    Double actualCalories,
    Double differenceCalories,
    Double completionRate,
    String message,
    String errorCode,
    String errorMessage
) {
    public static ExerciseSummaryResult success(String date,
                                                 double planned, double actual,
                                                 double diff, double rate) {
        String msg = rate >= 100
                ? "\u5df2\u5b8c\u6210\u4eca\u65e5\u8fd0\u52a8\u76ee\u6807"
                : String.format("\u4eca\u5929\u5b8c\u6210\u7ea6%.0f%%\u7684\u8fd0\u52a8\u76ee\u6807", rate);
        return new ExerciseSummaryResult(true, date, planned, actual, diff, rate, msg, null, null);
    }

    /** 今日没有设置运动计划目标：不存在“完成率”，避免出现 0/0=0% 的误导文案。 */
    public static ExerciseSummaryResult noPlanToday(String date, double actual) {
        String msg = "\u4eca\u65e5\u672a\u8bbe\u7f6e\u8fd0\u52a8\u8ba1\u5212\u76ee\u6807\u3002";
        return new ExerciseSummaryResult(true, date, 0.0, actual, 0.0, null, msg, null, null);
    }

    public static ExerciseSummaryResult failure(String errorCode, String errorMessage) {
        return new ExerciseSummaryResult(false, null, null, null, null, null, null, errorCode, errorMessage);
    }
}
