package com.example.ilinkbot.model.blogger;

/** 单篇小红书笔记的互动数据快照（来自 MCP get_my_profile）。 */
public record MyNoteMetrics(
        String noteId,
        String title,
        String noteUrl,
        int likeCount,
        int collectCount,
        int commentCount,
        int shareCount) {
}
