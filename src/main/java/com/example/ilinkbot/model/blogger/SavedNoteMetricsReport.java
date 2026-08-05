package com.example.ilinkbot.model.blogger;

/** 已存档日报的查询结果。 */
public record SavedNoteMetricsReport(
        boolean success,
        String errorCode,
        String errorMessage,
        String reportDate,
        int periodDays,
        String text
) {
    public static SavedNoteMetricsReport failure(String errorCode, String errorMessage) {
        return new SavedNoteMetricsReport(false, errorCode, errorMessage, null, 0, null);
    }

    public static SavedNoteMetricsReport ok(String reportDate, int periodDays, String text) {
        return new SavedNoteMetricsReport(true, null, null, reportDate, periodDays, text);
    }
}
