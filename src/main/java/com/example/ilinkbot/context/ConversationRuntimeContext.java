package com.example.ilinkbot.context;

import java.time.Instant;
import java.util.List;

/** 会话运行时上下文：一个 active Skill + 若干暂停 Session + 最多一个待确认高险操作。 */
public record ConversationRuntimeContext(
        long id,
        String conversationId,
        long userId,
        String activeSkillSessionId,
        List<String> pausedSkillSessionIds,
        String pendingConfirmationId,
        String lastCompletedSkillCode,
        String lastReadOnlyIntent,
        int unrelatedTurnCount,
        int topicVersion,
        Instant updatedAt
) {
    public ConversationRuntimeContext {
        pausedSkillSessionIds = pausedSkillSessionIds == null ? List.of() : List.copyOf(pausedSkillSessionIds);
    }

    public ConversationRuntimeContext withActiveSkillSessionId(String value) {
        return new ConversationRuntimeContext(id, conversationId, userId, value, pausedSkillSessionIds,
                pendingConfirmationId, lastCompletedSkillCode, lastReadOnlyIntent, unrelatedTurnCount,
                topicVersion, updatedAt);
    }

    public ConversationRuntimeContext withPausedSessions(List<String> value) {
        return new ConversationRuntimeContext(id, conversationId, userId, activeSkillSessionId, value,
                pendingConfirmationId, lastCompletedSkillCode, lastReadOnlyIntent, unrelatedTurnCount,
                topicVersion, updatedAt);
    }

    public ConversationRuntimeContext withPendingConfirmationId(String value) {
        return new ConversationRuntimeContext(id, conversationId, userId, activeSkillSessionId,
                pausedSkillSessionIds, value, lastCompletedSkillCode, lastReadOnlyIntent, unrelatedTurnCount,
                topicVersion, updatedAt);
    }

    public ConversationRuntimeContext withLastCompletedSkill(String value) {
        return new ConversationRuntimeContext(id, conversationId, userId, activeSkillSessionId,
                pausedSkillSessionIds, pendingConfirmationId, value, lastReadOnlyIntent, unrelatedTurnCount,
                topicVersion, updatedAt);
    }

    public ConversationRuntimeContext withLastReadOnlyIntent(String value) {
        return new ConversationRuntimeContext(id, conversationId, userId, activeSkillSessionId,
                pausedSkillSessionIds, pendingConfirmationId, lastCompletedSkillCode, value, unrelatedTurnCount,
                topicVersion, updatedAt);
    }

    public ConversationRuntimeContext withUnrelatedTurnCount(int value) {
        return new ConversationRuntimeContext(id, conversationId, userId, activeSkillSessionId,
                pausedSkillSessionIds, pendingConfirmationId, lastCompletedSkillCode, lastReadOnlyIntent, value,
                topicVersion, updatedAt);
    }

    public ConversationRuntimeContext withTopicVersion(int value) {
        return new ConversationRuntimeContext(id, conversationId, userId, activeSkillSessionId,
                pausedSkillSessionIds, pendingConfirmationId, lastCompletedSkillCode, lastReadOnlyIntent,
                unrelatedTurnCount, value, updatedAt);
    }
}
