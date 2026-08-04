package com.example.ilinkbot.skill.runtime.confirmation;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.model.skill.SkillConfirmationRecord;
import com.example.ilinkbot.db.repository.skill.SkillConfirmationRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 统一确认机制：服务端创建一次性 Confirmation，Token 只在服务端内部使用（只存哈希），
 * 用户通过明确语义确认；消费使用条件 UPDATE 保证单次。
 */
@Component
@RequiredArgsConstructor
public class ConfirmationRuntime {

    private final SkillConfirmationRepository repository;
    private final ClockProvider clockProvider;

    public SkillConfirmationRecord create(
            String sessionId,
            long userId,
            String skillCode,
            String actionCode,
            String previewHash,
            int dataVersion,
            int topicVersion,
            Duration ttl
    ) {
        String confirmationId = UUID.randomUUID().toString();
        String token = UUID.randomUUID().toString();
        Instant now = clockProvider.now();
        SkillConfirmationRecord record = new SkillConfirmationRecord(
                confirmationId, sessionId, userId, skillCode, actionCode, previewHash,
                dataVersion, topicVersion, sha256(token), ConfirmationStatus.PENDING,
                now.plus(ttl), null, now);
        repository.insert(record);
        return record;
    }

    public Optional<SkillConfirmationRecord> pendingForSession(String sessionId) {
        return repository.findPendingBySession(sessionId);
    }

    public Optional<SkillConfirmationRecord> findById(String confirmationId) {
        return repository.findById(confirmationId);
    }

    /** 原子单次消费：并发下只有一个调用方成功。 */
    public boolean consume(String confirmationId) {
        return repository.consumeIfPending(confirmationId, clockProvider.now());
    }

    public void invalidateBySession(String sessionId) {
        repository.invalidateBySession(sessionId);
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
