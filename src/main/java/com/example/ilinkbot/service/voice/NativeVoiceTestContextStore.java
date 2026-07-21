package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.model.voice.NativeVoiceCapability;
import com.example.ilinkbot.model.voice.NativeVoiceTestContext;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class NativeVoiceTestContextStore {

    private final VoiceReplyProperties properties;

    private final ConcurrentMap<String, NativeVoiceTestContext> contexts = new ConcurrentHashMap<>();

    private final ConcurrentMap<String, NativeVoiceCapability> capabilities = new ConcurrentHashMap<>();

    public void start(String userId) {
        Instant now = Instant.now();
        contexts.put(userId, new NativeVoiceTestContext(userId, now, now.plus(properties.getNativeEchoTest().getTtl())));
    }

    public Optional<NativeVoiceTestContext> active(String userId) {
        NativeVoiceTestContext context = contexts.get(userId);
        if (context == null) {
            return Optional.empty();
        }
        if (context.expired(Instant.now())) {
            contexts.remove(userId);
            return Optional.empty();
        }
        return Optional.of(context);
    }

    public boolean consumeIfActive(String userId) {
        return active(userId)
                .map(context -> contexts.remove(userId, context))
                .orElse(false);
    }

    public Optional<NativeVoiceCapability> recordConfirmation(String userId, String text) {
        if (!StringUtils.hasText(text)) {
            return Optional.empty();
        }
        String normalized = text.trim();
        if ("收到了".equals(normalized)) {
            capabilities.put(userId, NativeVoiceCapability.SUPPORTED);
            return Optional.of(NativeVoiceCapability.SUPPORTED);
        }
        if ("没收到".equals(normalized)) {
            capabilities.put(userId, NativeVoiceCapability.NOT_RENDERED);
            return Optional.of(NativeVoiceCapability.NOT_RENDERED);
        }
        return Optional.empty();
    }

    public NativeVoiceCapability capability(String userId) {
        return capabilities.getOrDefault(userId, NativeVoiceCapability.UNKNOWN);
    }
}
