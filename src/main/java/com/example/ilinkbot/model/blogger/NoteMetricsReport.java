package com.example.ilinkbot.model.blogger;

import java.util.List;

/** 小红书笔记数据报告（互动数据汇总 + 近 N 天变化）。 */
public record NoteMetricsReport(
        boolean success,
        String errorCode,
        String errorMessage,
        int periodDays,
        int noteCount,
        int totalLikes,
        int totalCollects,
        int totalComments,
        int totalShares,
        List<NoteGain> topGainers,
        String text) {

    public record NoteGain(
            String title,
            String noteUrl,
            int likeGrowth,
            int collectGrowth,
            int commentGrowth,
            int shareGrowth) {

        public int totalGrowth() {
            return likeGrowth + collectGrowth + commentGrowth + shareGrowth;
        }
    }

    public static NoteMetricsReport failure(String errorCode, String errorMessage) {
        return new NoteMetricsReport(false, errorCode, errorMessage,
                0, 0, 0, 0, 0, 0, List.of(), null);
    }

    public static NoteMetricsReport success(int periodDays, int noteCount,
            int totalLikes, int totalCollects, int totalComments, int totalShares,
            List<NoteGain> topGainers, String text) {
        return new NoteMetricsReport(true, null, null, periodDays, noteCount,
                totalLikes, totalCollects, totalComments, totalShares, topGainers, text);
    }
}
