package com.example.ilinkbot.intent;

import com.example.ilinkbot.config.AudioProperties;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class AudioIntentDetector {

    private final AudioProperties properties;

    private final Clock clock = Clock.systemDefaultZone();

    private final Map<String, PendingAudioTask> pendingTasks = new ConcurrentHashMap<>();

    public boolean shouldAnalyzeRawAudio(String userId, String transcript) {
        cleanupExpired();
        if (StringUtils.hasText(userId) && pendingTasks.containsKey(userId)) {
            return true;
        }
        if (!StringUtils.hasText(transcript)) {
            return true;
        }
        return containsAny(transcript, properties.getRawAnalysisHints());
    }

    public boolean registerPendingIfNeeded(String userId, String text) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(text)) {
            return false;
        }
        if (!containsAny(text, properties.getPendingAnalysisHints())) {
            return false;
        }
        registerPending(userId, text);
        return true;
    }

    public boolean registerPending(String userId, String instruction) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(instruction)) {
            return false;
        }
        pendingTasks.put(userId, new PendingAudioTask(instruction, Instant.now(clock).plus(properties.getPendingContextTtl())));
        return true;
    }

    public Optional<String> consumePendingInstruction(String userId) {
        cleanupExpired();
        if (!StringUtils.hasText(userId)) {
            return Optional.empty();
        }
        PendingAudioTask task = pendingTasks.remove(userId);
        if (task == null || task.expiresAt().isBefore(Instant.now(clock))) {
            return Optional.empty();
        }
        return Optional.of(task.instruction());
    }

    public String format(VoiceItem voiceItem) {
        if (voiceItem == null || voiceItem.getEncode_type() == null) {
            return properties.getModel().getDefaultAudioFormat();
        }
        return switch (voiceItem.getEncode_type()) {
            case 1 -> "amr";
            case 2 -> "mp3";
            case 3 -> "wav";
            case 4 -> "aac";
            default -> properties.getModel().getDefaultAudioFormat();
        };
    }

    private boolean containsAny(String text, Iterable<String> hints) {
        String normalized = text.toLowerCase(Locale.ROOT);
        for (String hint : hints) {
            if (StringUtils.hasText(hint) && normalized.contains(hint.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private void cleanupExpired() {
        Instant now = Instant.now(clock);
        pendingTasks.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
    }

    private record PendingAudioTask(String instruction, Instant expiresAt) {
    }
}
