package com.example.ilinkbot.skill.runtime.idempotency;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.db.model.skill.SkillIdempotencyRecord;
import com.example.ilinkbot.db.repository.skill.SkillIdempotencyRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 服务端幂等：键由 userId+skill+action+业务参数指纹生成，唯一约束 + 条件插入防并发重复写。 */
@Component
@RequiredArgsConstructor
public class IdempotencyRuntime {

    private final SkillIdempotencyRepository repository;
    private final ClockProvider clockProvider;
    private final ObjectMapper objectMapper;
    private final SkillRuntimeProperties properties;

    public String key(long userId, String skillCode, String actionCode, Map<String, Object> parameters) {
        String canonical = canonicalJson(parameters);
        return sha256(userId + "|" + skillCode + "|" + actionCode + "|" + canonical);
    }

    public Optional<String> existingResult(String key) {
        return repository.findByIdempotencyKey(key)
                .filter(record -> "COMPLETED".equals(record.status()))
                .map(SkillIdempotencyRecord::resultReference);
    }

    /** 抢占幂等记录；返回 false 表示并发者已先写入。 */
    public boolean claim(long userId, String skillCode, String actionCode, String key,
            Map<String, Object> parameters) {
        String fingerprint = canonicalJson(parameters);
        if (repository.insertIfAbsent(new SkillIdempotencyRecord(
                key, userId, skillCode, actionCode, fingerprint, "IN_PROGRESS", "",
                clockProvider.now(), null))) {
            return true;
        }
        // 已存在记录：若为超时未完成的残留（如进程中断），允许接管重试
        return repository.reclaimStaleIfNeeded(key,
                clockProvider.now().minus(properties.getIdempotencyReclaimTtl()), clockProvider.now());
    }

    public void complete(String key, String resultReference) {
        repository.complete(key, resultReference, clockProvider.now());
    }

    /** 失败后删除记录，允许重试重新抢占。 */
    public void delete(String key) {
        repository.delete(key);
    }

    private String canonicalJson(Map<String, Object> parameters) {
        try {
            return objectMapper.writeValueAsString(new TreeMap<>(parameters == null ? Map.of() : parameters));
        } catch (Exception exception) {
            throw new IllegalStateException("idempotency fingerprint failed", exception);
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
