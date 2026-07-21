package com.example.ilinkbot.model.voice;

import java.util.Arrays;
import org.springframework.util.StringUtils;

public record GeneratedAudio(
        byte[] bytes,
        String format,
        String mimeType,
        Integer sampleRate,
        Integer durationMs,
        Integer channels,
        Integer bitsPerSample,
        String model,
        String maskedVoiceId
) {

    public GeneratedAudio {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("generated audio bytes must not be empty");
        }
        bytes = Arrays.copyOf(bytes, bytes.length);
        if (!StringUtils.hasText(format)) {
            throw new IllegalArgumentException("audio format must not be blank");
        }
    }

    @Override
    public byte[] bytes() {
        return Arrays.copyOf(bytes, bytes.length);
    }
}
