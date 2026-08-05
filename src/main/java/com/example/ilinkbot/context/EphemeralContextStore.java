package com.example.ilinkbot.context;

import com.example.ilinkbot.db.model.EphemeralContext;
import com.example.ilinkbot.db.repository.EphemeralContextRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 临时上下文的统一持久化入口：序列化 payload + 原子抢占 + 过期清理。
 * 时间由调用方传入，便于测试控制 TTL。
 */
@Component
@RequiredArgsConstructor
public class EphemeralContextStore {

    private final EphemeralContextRepository repository;
    private final ObjectMapper objectMapper;

    public EphemeralContext save(String userKey, String contextType, String contextKey, Object payload,
            String summary, String optionsJson, Duration ttl, Instant now) {
        Instant expiresAt = now.plus(ttl);
        return repository.upsert(new EphemeralContext(
                0, userKey, contextType, contextKey, toJson(payload), summary, optionsJson,
                "PENDING", -1, now, expiresAt, now));
    }

    public Optional<EphemeralContext> find(String userKey, String contextType) {
        return repository.findByUserAndType(userKey, contextType);
    }

    public boolean claimPending(long id, String userKey, String newStatus, int selectedIndex,
            Instant now, Instant newExpiresAt) {
        return repository.claimPending(id, userKey, newStatus, selectedIndex, now, newExpiresAt);
    }

    public boolean claimExpired(long id, String userKey, Instant now, Instant newExpiresAt) {
        return repository.claimExpired(id, userKey, now, newExpiresAt);
    }

    public void delete(String userKey, String contextType) {
        repository.delete(userKey, contextType);
    }

    public int deleteExpired(Instant now) {
        return repository.deleteExpired(now);
    }

    public <T> T readPayload(EphemeralContext context, Class<T> type) {
        try {
            return objectMapper.readValue(context.payloadJson(), type);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("ephemeral context payload deserialization failed", exception);
        }
    }

    private String toJson(Object payload) {
        if (payload == null) {
            return "{}";
        }
        if (payload instanceof String text) {
            return text;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("ephemeral context payload serialization failed", exception);
        }
    }
}
