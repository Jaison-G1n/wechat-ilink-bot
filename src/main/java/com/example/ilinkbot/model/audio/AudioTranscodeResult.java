package com.example.ilinkbot.model.audio;

import java.util.Arrays;

public record AudioTranscodeResult(
        byte[] wavBytes,
        int sampleRate,
        int bitsPerSample,
        int channels,
        int durationMs
) {

    public AudioTranscodeResult {
        if (wavBytes == null || wavBytes.length == 0) {
            throw new IllegalArgumentException("normalized wav bytes must not be empty");
        }
        wavBytes = Arrays.copyOf(wavBytes, wavBytes.length);
        if (sampleRate <= 0 || bitsPerSample <= 0 || channels <= 0 || durationMs <= 0) {
            throw new IllegalArgumentException("invalid normalized audio metadata");
        }
    }

    @Override
    public byte[] wavBytes() {
        return Arrays.copyOf(wavBytes, wavBytes.length);
    }
}
