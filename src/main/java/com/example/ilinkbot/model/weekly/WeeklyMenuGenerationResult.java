package com.example.ilinkbot.model.weekly;

import java.util.List;

/** 专用整周菜单生成结果，不包含营养、采购或运动计算。 */
public record WeeklyMenuGenerationResult(
        boolean success,
        List<WeeklyDayPlan> days,
        String errorCode,
        String errorMessage
) {
    public WeeklyMenuGenerationResult {
        days = days == null ? List.of() : List.copyOf(days);
    }

    public static WeeklyMenuGenerationResult success(List<WeeklyDayPlan> days) {
        return new WeeklyMenuGenerationResult(true, days, null, null);
    }

    public static WeeklyMenuGenerationResult failure(String code, String message) {
        return new WeeklyMenuGenerationResult(false, List.of(), code, message);
    }
}
