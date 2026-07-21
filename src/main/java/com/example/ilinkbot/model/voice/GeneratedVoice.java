package com.example.ilinkbot.model.voice;

import java.util.Arrays;
import org.springframework.util.StringUtils;

public record GeneratedVoice(
        byte[] bytes,
        String fileName,
        String format,
        String mimeType,
        Integer durationMs,
        Integer sampleRate,
        Integer encodeType,
        Integer bitsPerSample,
        Integer channels
) {

    public GeneratedVoice {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("voice bytes must not be empty");
        }
        bytes = Arrays.copyOf(bytes, bytes.length);
        if (!StringUtils.hasText(fileName) || !StringUtils.hasText(format)) {
            throw new IllegalArgumentException("voice file name and format must not be blank");
        }
        if (!fileName.endsWith("." + format)) {
            throw new IllegalArgumentException("voice file extension must match format");
        }
        if (durationMs == null || durationMs <= 0 || sampleRate == null || sampleRate <= 0) {
            throw new IllegalArgumentException("voice duration and sample rate must be positive");
        }
        if (encodeType == null || encodeType <= 0 || bitsPerSample == null || bitsPerSample <= 0 || channels == null || channels <= 0) {
            throw new IllegalArgumentException("invalid voice encoding metadata");
        }
    }

    @Override
    public byte[] bytes() {
        return Arrays.copyOf(bytes, bytes.length);
    }
}
