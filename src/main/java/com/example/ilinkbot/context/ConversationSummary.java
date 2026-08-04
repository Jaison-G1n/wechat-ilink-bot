package com.example.ilinkbot.context;

import java.time.Instant;
import java.util.List;

/** 结构化会话摘要，由确定性状态生成，不逐条调用模型。 */
public record ConversationSummary(
        long summaryId,
        long userId,
        String conversationId,
        String topic,
        String goal,
        List<String> constraints,
        List<String> decisions,
        List<String> openItems,
        String activeSkillSessionId,
        List<String> pausedSkillSessionIds,
        Instant createdAt,
        Instant updatedAt,
        long version
) {
    public ConversationSummary {
        constraints = constraints == null ? List.of() : List.copyOf(constraints);
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
        openItems = openItems == null ? List.of() : List.copyOf(openItems);
        pausedSkillSessionIds = pausedSkillSessionIds == null ? List.of() : List.copyOf(pausedSkillSessionIds);
    }
}
