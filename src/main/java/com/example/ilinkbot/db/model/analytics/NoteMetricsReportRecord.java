package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

/** 已存档的小红书数据日报（每人每天一条，可覆盖）。 */
public record NoteMetricsReportRecord(
        long id,
        long userId,
        String reportDate,
        int periodDays,
        int noteCount,
        int totalLikes,
        int totalCollects,
        int totalComments,
        int totalShares,
        String topNotesJson,
        String reportText,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
