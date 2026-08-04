package com.example.ilinkbot.skill.runtime.session;

import java.util.Optional;

/** SkillSession 持久化接口：SQLite + 乐观锁 version，查询按 userId 隔离。 */
public interface SkillSessionStore {

    SkillSession create(SkillSession session);

    Optional<SkillSession> findById(String sessionId, long userId);

    Optional<SkillSession> findActiveByConversation(String conversationId, long userId);

    /** 乐观锁更新：version 不匹配或状态不合法时不更新并抛异常。 */
    SkillSession update(SkillSession session);

    Optional<SkillSession> findLatestBySkill(String conversationId, long userId, String skillCode);
}
