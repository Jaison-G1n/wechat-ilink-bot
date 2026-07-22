package com.example.ilinkbot.service.voice.impl;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.model.audio.AudioTranscodeResult;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.service.voice.AudioProcessRunner;
import com.example.ilinkbot.service.voice.AudioTranscodeService;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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

    public static final String ERROR_TRANSCODE_UNAVAILABLE = "AUDIO_TRANSCODE_UNAVAILABLE";
    public static final String ERROR_FFMPEG_FAILED = "AUDIO_FFMPEG_FAILED";
    public static final String ERROR_SILK_FAILED = "AUDIO_SILK_FAILED";

    private final VoiceReplyProperties properties;

    private final AudioProcessRunner processRunner;

    @Override
    public AudioTranscodeResult normalizeForVoice(GeneratedAudio sourceAudio) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("voice-normalize-");
            Path input = tempDir.resolve("input." + sourceAudio.format());
            Path output = tempDir.resolve("normalized.wav");
            Files.write(input, sourceAudio.bytes());

            List<String> command = List.of(
                    properties.getTranscode().getFfmpegCommand(),
                    "-y",
                    "-i", input.toString(),
                    "-vn",
                    "-ac", "1",
                    "-ar", "44100",
                    "-ar", String.valueOf(properties.getTranscode().getOutputSampleRate()),
                    "-c:a", "pcm_s16le",
                    output.toString()
            );
            processRunner.run(command, properties.getTranscode().getTimeout(), "ffmpeg normalize");

            byte[] wavBytes = Files.readAllBytes(output);
            WavMetadata metadata = parseWavMetadata(wavBytes);
            log.info("语音标准化完成 format=wav size={} durationMs={} sampleRate={}", wavBytes.length, metadata.durationMs(), metadata.sampleRate());
            return new AudioTranscodeResult(wavBytes, metadata.sampleRate(), metadata.bitsPerSample(), metadata.channels(), metadata.durationMs());
        } catch (IOException e) {
            log.error("语音标准化失败", e);
            throw new IllegalStateException(ERROR_FFMPEG_FAILED, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("语音标准化被中断", e);
            throw new IllegalStateException(ERROR_FFMPEG_FAILED, e);
        } finally {
            deleteTempDir(tempDir);
        }
    }

    @Override
    public GeneratedVoice encodeToSilk(AudioTranscodeResult normalizedAudio) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("voice-silk-");
            Path input = tempDir.resolve("normalized.wav");
            Path output = tempDir.resolve("reply.silk");
            Files.write(input, normalizedAudio.wavBytes());

            List<String> command = List.of(
                    properties.getTranscode().getNodeCommand(),
                    properties.getTranscode().getSilkScriptPath(),
                    "encode",
                    input.toString(),
                    output.toString()
            );
            processRunner.run(command, properties.getTranscode().getTimeout(), "silk encode");
            byte[] silkBytes = Files.readAllBytes(output);
            log.info("SILK编码完成 size={} durationMs={} sampleRate={}", silkBytes.length, normalizedAudio.durationMs(), normalizedAudio.sampleRate());
            return new GeneratedVoice(
                    silkBytes,
                    "reply.silk",
                    "silk",
                    "audio/silk",
                    normalizedAudio.durationMs(),
                    normalizedAudio.sampleRate(),
                    6,
                    normalizedAudio.bitsPerSample(),
                    normalizedAudio.channels()
            );
        } catch (IOException e) {
            log.error("SILK编码失败", e);
            throw new IllegalStateException(ERROR_SILK_FAILED, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("SILK编码被中断", e);
            throw new IllegalStateException(ERROR_SILK_FAILED, e);
        } finally {
            deleteTempDir(tempDir);
        }
    }

    @Override
    public GeneratedAudio convertToPlayableMp3(GeneratedAudio sourceAudio) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("voice-mp3-");
            Path input = tempDir.resolve("input." + sourceAudio.format());
            Path output = tempDir.resolve("reply.mp3");
            Files.write(input, sourceAudio.bytes());

            List<String> command = List.of(
                    properties.getTranscode().getFfmpegCommand(),
                    "-y",
                    "-i", input.toString(),
                    "-vn",
                    "-ac", "1",
                    "-ar", "44100",
                    "-b:a", "96k",
                    "-f", "mp3",
                    output.toString()
            );
            processRunner.run(command, properties.getTranscode().getTimeout(), "ffmpeg mp3 fallback");

            byte[] mp3Bytes = Files.readAllBytes(output);
            validateMp3(mp3Bytes);
            log.info("语音文件降级 MP3 转换完成 format=mp3 size={}", mp3Bytes.length);
            return new GeneratedAudio(
                    mp3Bytes,
                    "mp3",
                    "audio/mpeg",
                    null,
                    sourceAudio.durationMs(),
                    1,
                    null,
                    sourceAudio.model(),
                    sourceAudio.maskedVoiceId()
            );
        } catch (IOException e) {
            log.error("语音文件降级 MP3 转换失败", e);
            throw new IllegalStateException(ERROR_FFMPEG_FAILED, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("语音文件降级 MP3 转换被中断", e);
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

    private WavMetadata parseWavMetadata(byte[] wavBytes) {
        if (wavBytes.length < 44 || wavBytes[0] != 'R' || wavBytes[1] != 'I' || wavBytes[2] != 'F' || wavBytes[3] != 'F') {
            throw new IllegalStateException(ERROR_FFMPEG_FAILED);
        }
        ByteBuffer buffer = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN);
        int channels = Short.toUnsignedInt(buffer.getShort(22));
        int sampleRate = buffer.getInt(24);
        int byteRate = buffer.getInt(28);
        int bitsPerSample = Short.toUnsignedInt(buffer.getShort(34));
        int dataSize = findDataChunkSize(wavBytes);
        int durationMs = (int) Math.max(1, (dataSize * 1000L) / Math.max(1, byteRate));
        return new WavMetadata(sampleRate, bitsPerSample, channels, durationMs);
    }

    private int findDataChunkSize(byte[] wavBytes) {
        for (int i = 12; i + 8 <= wavBytes.length; i++) {
            if (wavBytes[i] == 'd' && wavBytes[i + 1] == 'a' && wavBytes[i + 2] == 't' && wavBytes[i + 3] == 'a') {
                return ByteBuffer.wrap(wavBytes, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            }
        }
        return wavBytes.length - 44;
    }

    private void deleteTempDir(Path tempDir) {
        if (tempDir == null || !Files.exists(tempDir)) {
            return;
        }
        try (var paths = Files.walk(tempDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.warn("临时音频文件删除失败 path={}", path);
                }
            });
        } catch (IOException e) {
            log.warn("临时音频目录清理失败 path={}", tempDir);
        }
    }

    private record WavMetadata(int sampleRate, int bitsPerSample, int channels, int durationMs) {
    }
}
