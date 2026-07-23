package com.example.ilinkbot.service.voice.impl;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.service.voice.AudioProcessRunner;
import com.example.ilinkbot.service.voice.AudioTranscodeService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExternalProcessAudioTranscodeService implements AudioTranscodeService {

    public static final String ERROR_FFMPEG_FAILED = "AUDIO_FFMPEG_FAILED";

    private final VoiceReplyProperties properties;
    private final AudioProcessRunner processRunner;

    @Override
    public GeneratedAudio convertToPlayableMp3(GeneratedAudio sourceAudio) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("voice-mp3-");
            Path input = tempDir.resolve("input." + sourceAudio.format());
            Path output = tempDir.resolve("reply.mp3");
            Files.write(input, sourceAudio.bytes());
            processRunner.run(List.of(
                    properties.getTranscode().getFfmpegCommand(), "-y", "-i", input.toString(),
                    "-vn", "-ac", "1", "-b:a", "96k", "-f", "mp3", output.toString()
            ), properties.getTranscode().getTimeout(), "ffmpeg mp3 conversion");

            byte[] mp3Bytes = Files.readAllBytes(output);
            validateMp3(mp3Bytes);
            return new GeneratedAudio(mp3Bytes, "mp3", "audio/mpeg", null, sourceAudio.durationMs(), 1, null,
                    sourceAudio.model(), sourceAudio.maskedVoiceId());
        } catch (IOException e) {
            throw new IllegalStateException(ERROR_FFMPEG_FAILED, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ERROR_FFMPEG_FAILED, e);
        } finally {
            deleteTempDir(tempDir);
        }
    }

    private void validateMp3(byte[] bytes) {
        boolean id3 = bytes.length >= 3 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3';
        boolean frameSync = bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0;
        if (!id3 && !frameSync) {
            throw new IllegalStateException(ERROR_FFMPEG_FAILED);
        }
    }

    private void deleteTempDir(Path tempDir) {
        if (tempDir == null || !Files.exists(tempDir)) return;
        try (var paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.warn("Temporary audio file deletion failed path={}", path);
                }
            });
        } catch (IOException e) {
            log.warn("Temporary audio directory cleanup failed path={}", tempDir);
        }
    }
}
