package com.example.ilinkbot.db.model;

import java.time.Instant;

/** 临时上下文（follow-up 提案 / 健康多轮 / 语音追问 / 待处理语音指令）的一行持久化状态。 */
public record EphemeralContext(
        long id,
        String userKey,
        String contextType,
        String contextKey,
        String payloadJson,
        String summary,
        String optionsJson,
        String status,
        int selectedIndex,
        Instant createdAt,
        Instant expiresAt,
        Instant updatedAt
) {
    public EphemeralContext {
        contextKey = contextKey == null ? "" : contextKey;
        payloadJson = payloadJson == null ? "{}" : payloadJson;
        summary = summary == null ? "" : summary;
        optionsJson = optionsJson == null ? "[]" : optionsJson;
    }
}
