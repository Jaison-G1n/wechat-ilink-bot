package com.example.ilinkbot.model.blogger;

import java.util.List;

/** 查询"我的小红书笔记互动数据"的工具返回结果。 */
public record MyNoteTrafficResult(
        boolean success,
        String errorCode,
        String errorMessage,
        int noteCount,
        List<MyNoteMetrics> notes) {

    public static MyNoteTrafficResult failure(String errorCode, String errorMessage) {
        return new MyNoteTrafficResult(false, errorCode, errorMessage, 0, List.of());
    }

    public static MyNoteTrafficResult success(List<MyNoteMetrics> notes) {
        return new MyNoteTrafficResult(true, null, null, notes.size(), notes);
    }
}
