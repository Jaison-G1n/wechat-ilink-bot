package com.example.ilinkbot.intent;

import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.db.model.EphemeralContext;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class AudioIntentDetector {

    private static final String CONTEXT_TYPE = "PENDING_AUDIO";

    private final AudioProperties properties;
    private final EphemeralContextStore store;

    private final Clock clock = Clock.systemDefaultZone();

    public boolean shouldAnalyzeRawAudio(String userId, String transcript) {
        if (hasActivePending(userId)) {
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
        store.save(userId, CONTEXT_TYPE, "", instruction, null, null,
                properties.getPendingContextTtl(), Instant.now(clock));
        return true;
    }

    public Optional<String> consumePendingInstruction(String userId) {
        if (!StringUtils.hasText(userId)) {
            return Optional.empty();
        }
        Optional<EphemeralContext> row = store.find(userId, CONTEXT_TYPE);
        if (row.isEmpty()) {
            return Optional.empty();
        }
        String instruction = row.get().payloadJson();
        boolean live = row.get().expiresAt().isAfter(Instant.now(clock));
        store.delete(userId, CONTEXT_TYPE);
        return live && StringUtils.hasText(instruction) ? Optional.of(instruction) : Optional.empty();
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

    private boolean hasActivePending(String userId) {
        if (!StringUtils.hasText(userId)) {
            return false;
        }
        Optional<EphemeralContext> row = store.find(userId, CONTEXT_TYPE);
        if (row.isEmpty()) {
            return false;
        }
        if (!row.get().expiresAt().isAfter(Instant.now(clock))) {
            store.delete(userId, CONTEXT_TYPE);
            return false;
        }
        return true;
    }
}
