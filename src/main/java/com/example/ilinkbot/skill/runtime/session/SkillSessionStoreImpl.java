package com.example.ilinkbot.skill.runtime.session;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.repository.skill.SkillSessionRepository;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SkillSessionStoreImpl implements SkillSessionStore {

    private final SkillSessionRepository repository;
    private final ClockProvider clockProvider;

    @Override
    public SkillSession create(SkillSession session) {
        repository.insert(session);
        return session;
    }

    @Override
    public Optional<SkillSession> findById(String sessionId, long userId) {
        return repository.findById(sessionId, userId).flatMap(this::expireIfNeeded);
    }

    @Override
    public Optional<SkillSession> findActiveByConversation(String conversationId, long userId) {
        return repository.findActiveByConversation(conversationId, userId).flatMap(this::expireIfNeeded);
    }

    @Override
    public SkillSession update(SkillSession session) {
        if (!repository.updateWithVersion(session)) {
            throw new IllegalStateException("skill session concurrent modification");
        }
        return session.withBumpedVersion(clockProvider.now());
    }

    @Override
    public Optional<SkillSession> findLatestBySkill(String conversationId, long userId, String skillCode) {
        return repository.findLatestBySkill(conversationId, userId, skillCode).flatMap(this::expireIfNeeded);
    }

    private Optional<SkillSession> expireIfNeeded(SkillSession session) {
        if (!session.isExpired(clockProvider.now())) {
            return Optional.of(session);
        }
        SkillSession expired = session.withState(SkillSessionState.EXPIRED, clockProvider.now());
        try {
            repository.updateWithVersion(expired);
        } catch (RuntimeException ignored) {
            // 过期清理失败不影响读取路径
        }
        return Optional.empty();
    }

    Instant now() {
        return clockProvider.now();
    }
}
