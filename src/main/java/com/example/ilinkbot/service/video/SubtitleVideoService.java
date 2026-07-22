package com.example.ilinkbot.service.video;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.service.voice.AudioProcessRunner;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubtitleVideoService {

    public static final String ERROR_GENERATION_FAILED = "SUBTITLE_VIDEO_GENERATION_FAILED";
    public static final String ERROR_VALIDATION_FAILED = "VIDEO_VALIDATION_FAILED";
    public static final String ERROR_DURATION_MISMATCH = "VIDEO_DURATION_MISMATCH";

    private static final Pattern PRIMARY_SPLIT = Pattern.compile("(?<=[。！？!?；;\\n])");
    private static final Pattern SECONDARY_SPLIT = Pattern.compile("(?<=[，,、：:])");
    private static final int MAX_SEGMENT_CODE_POINTS = 22;
    private static final int MIN_MERGE_WEIGHT = 6;

    private final VoiceReplyProperties properties;
    private final MediaStorageService mediaStorageService;
    private final AudioProcessRunner processRunner;
    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;

    public SubtitleVideoResult generate(String answerText, String audioStoragePath) {
        String cleanedText = normalizeText(answerText);
        if (!StringUtils.hasText(cleanedText)) {
            throw new IllegalArgumentException("answer text must not be blank");
        }
        if (!StringUtils.hasText(audioStoragePath)) {
            throw new IllegalArgumentException("audio storage path must not be blank");
        }

        Path sourceAudio = mediaStorageService.resolveExisting(audioStoragePath);
        validateMp3PathAndHeader(sourceAudio);
        Path tempDirectory = null;
        try {
            tempDirectory = Files.createTempDirectory("subtitle-video-");
            Path inputAudio = tempDirectory.resolve("input.mp3");
            Files.copy(sourceAudio, inputAudio, StandardCopyOption.REPLACE_EXISTING);

            ProbeInfo audioInfo = probe(inputAudio, tempDirectory, "ffprobe input audio");
            validateAudioProbe(audioInfo);
            List<SubtitleSegment> segments = buildTimeline(cleanedText, audioInfo.durationMs());
            Files.writeString(tempDirectory.resolve("subtitles.ass"), buildAss(segments), StandardCharsets.UTF_8);

            List<String> command = buildFfmpegCommand(tempDirectory, audioInfo.durationMs());
            processRunner.run(command, properties.getVideo().getTimeout(), "ffmpeg subtitle video", tempDirectory);

            Path output = tempDirectory.resolve("output.mp4");
            validateMp4HeaderAndSize(output);
            ProbeInfo videoInfo = probe(output, tempDirectory, "ffprobe output video");
            validateVideoProbe(videoInfo, audioInfo.durationMs());

            byte[] videoBytes = Files.readAllBytes(output);
            StoredMedia stored = mediaStorageService.store(new MediaStorageRequest(
                    videoBytes, MediaType.VIDEO, "video/mp4", Instant.now()
            ));
            log.info(
                    "Subtitle video generated subtitleCount={} durationMs={} width={} height={} size={}",
                    segments.size(), videoInfo.durationMs(), videoInfo.width(), videoInfo.height(), stored.sizeBytes()
            );
            return new SubtitleVideoResult(
                    stored.relativeStoragePath(), Math.toIntExact(videoInfo.durationMs()), videoInfo.width(), videoInfo.height(),
                    stored.sizeBytes(), stored.sha256()
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ERROR_GENERATION_FAILED, e);
        } catch (IOException e) {
            throw new IllegalStateException(ERROR_GENERATION_FAILED, e);
        } finally {
            deleteTempDirectory(tempDirectory);
        }
    }

    private ProbeInfo probe(Path media, Path workingDirectory, String operation) throws IOException, InterruptedException {
        List<String> command = List.of(
                properties.getVideo().getFfprobeCommand(),
                "-v", "error",
                "-print_format", "json",
                "-show_format",
                "-show_streams",
                media.getFileName().toString()
        );
        String output = processRunner.runForOutput(command, properties.getVideo().getTimeout(), operation, workingDirectory);
        try {
            JsonNode root = objectMapper.readTree(output);
            JsonNode format = root.path("format");
            String formatName = format.path("format_name").asText("");
            long durationMs = Math.round(Double.parseDouble(format.path("duration").asText("0")) * 1000D);
            String videoCodec = "";
            String audioCodec = "";
            String pixelFormat = "";
            int width = 0;
            int height = 0;
            JsonNode streams = root.path("streams");
            if (!streams.isArray()) throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": invalid streams");
            for (JsonNode stream : streams) {
                String type = stream.path("codec_type").asText("");
                if ("video".equals(type)) {
                    videoCodec = stream.path("codec_name").asText("");
                    pixelFormat = stream.path("pix_fmt").asText("");
                    width = stream.path("width").asInt(0);
                    height = stream.path("height").asInt(0);
                } else if ("audio".equals(type)) {
                    audioCodec = stream.path("codec_name").asText("");
                }
            }
            return new ProbeInfo(formatName, videoCodec, audioCodec, pixelFormat, width, height, durationMs);
        } catch (NumberFormatException | IOException e) {
            throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": invalid ffprobe JSON", e);
        }
    }

    private void validateAudioProbe(ProbeInfo probe) {
        if (probe.durationMs() <= 0 || !probe.formatName().toLowerCase(Locale.ROOT).contains("mp3")
                || !"mp3".equalsIgnoreCase(probe.audioCodec())) {
            throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": input is not a valid MP3");
        }
    }

    private void validateVideoProbe(ProbeInfo probe, long audioDurationMs) {
        VoiceReplyProperties.Video video = properties.getVideo();
        String format = probe.formatName().toLowerCase(Locale.ROOT);
        if ((!format.contains("mp4") && !format.contains("mov"))
                || !"h264".equalsIgnoreCase(probe.videoCodec())
                || !"aac".equalsIgnoreCase(probe.audioCodec())
                || !"yuv420p".equalsIgnoreCase(probe.pixelFormat())
                || probe.width() != video.getWidth()
                || probe.height() != video.getHeight()
                || probe.durationMs() <= 0) {
            throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": output stream mismatch");
        }
        long tolerance = Math.max(1_000L, Math.round(audioDurationMs * 0.05D));
        if (Math.abs(probe.durationMs() - audioDurationMs) > tolerance) {
            throw new IllegalStateException(ERROR_DURATION_MISMATCH);
        }
    }

    private List<String> buildFfmpegCommand(Path tempDirectory, long audioDurationMs) throws IOException {
        VoiceReplyProperties.Video video = properties.getVideo();
        List<String> command = new ArrayList<>();
        command.add(properties.getTranscode().getFfmpegCommand());
        command.add("-y");

        Resource background = resourceLoader.getResource(video.getBackgroundImage());
        if (background.exists()) {
            try (InputStream input = background.getInputStream()) {
                Files.copy(input, tempDirectory.resolve("background.png"), StandardCopyOption.REPLACE_EXISTING);
            }
            command.addAll(List.of("-loop", "1", "-framerate", String.valueOf(video.getFrameRate()), "-i", "background.png"));
        } else {
            command.addAll(List.of(
                    "-f", "lavfi", "-i",
                    "color=c=0x202124:s=" + video.getWidth() + "x" + video.getHeight() + ":r=" + video.getFrameRate()
            ));
        }
        command.addAll(List.of(
                "-i", "input.mp3",
                "-vf", "scale=" + video.getWidth() + ":" + video.getHeight()
                        + ":force_original_aspect_ratio=increase,crop=" + video.getWidth() + ":" + video.getHeight()
                        + ",ass=subtitles.ass",
                "-map", "0:v:0",
                "-map", "1:a:0",
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-crf", "26",
                "-r", String.valueOf(video.getFrameRate()),
                "-pix_fmt", "yuv420p",
                "-c:a", "aac",
                "-b:a", "96k",
                "-movflags", "+faststart",
                "-shortest",
                "-t", String.format(Locale.ROOT, "%.3f", audioDurationMs / 1_000D),
                "output.mp4"
        ));
        return List.copyOf(command);
    }

    private List<SubtitleSegment> buildTimeline(String text, long durationMs) {
        List<String> pieces = splitText(text);
        double totalWeight = pieces.stream().mapToDouble(this::weight).sum();
        if (totalWeight <= 0) throw new IllegalArgumentException("answer text has no subtitle content");

        List<SubtitleSegment> result = new ArrayList<>();
        long start = 0;
        double cumulative = 0;
        long minimum = Math.min(1_000L, Math.max(10L, durationMs / Math.max(1, pieces.size())));
        for (int index = 0; index < pieces.size(); index++) {
            cumulative += weight(pieces.get(index));
            long end = index == pieces.size() - 1
                    ? durationMs
                    : Math.round(durationMs * cumulative / totalWeight);
            long latestEnd = durationMs - (long) (pieces.size() - index - 1) * minimum;
            end = Math.min(latestEnd, Math.max(start + minimum, end));
            result.add(new SubtitleSegment(start, end, pieces.get(index)));
            start = end;
        }
        return List.copyOf(result);
    }

    private List<String> splitText(String text) {
        List<String> initial = splitByPattern(text, PRIMARY_SPLIT);
        List<String> expanded = new ArrayList<>();
        for (String piece : initial) {
            if (piece.codePointCount(0, piece.length()) > MAX_SEGMENT_CODE_POINTS) {
                for (String secondary : splitByPattern(piece, SECONDARY_SPLIT)) hardSplit(secondary, expanded);
            } else {
                expanded.add(piece);
            }
        }

        List<String> merged = new ArrayList<>();
        String pending = "";
        for (String piece : expanded) {
            pending = pending.isEmpty() ? piece : pending + piece;
            if (weight(pending) >= MIN_MERGE_WEIGHT) {
                merged.add(pending);
                pending = "";
            }
        }
        if (!pending.isEmpty()) {
            if (merged.isEmpty()) merged.add(pending);
            else merged.set(merged.size() - 1, merged.getLast() + pending);
        }
        return merged;
    }

    private List<String> splitByPattern(String text, Pattern pattern) {
        List<String> result = new ArrayList<>();
        for (String value : pattern.split(text)) {
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) result.add(trimmed);
        }
        return result;
    }

    private void hardSplit(String text, List<String> output) {
        int[] codePoints = text.codePoints().toArray();
        for (int offset = 0; offset < codePoints.length; offset += MAX_SEGMENT_CODE_POINTS) {
            int length = Math.min(MAX_SEGMENT_CODE_POINTS, codePoints.length - offset);
            output.add(new String(codePoints, offset, length));
        }
    }

    private double weight(String text) {
        double result = 0;
        boolean inLatinWord = false;
        boolean inNumber = false;
        for (int codePoint : text.codePoints().toArray()) {
            if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
                result += 1;
                inLatinWord = false;
                inNumber = false;
            } else if (Character.isLetter(codePoint)) {
                if (!inLatinWord) result += 1;
                inLatinWord = true;
                inNumber = false;
            } else if (Character.isDigit(codePoint)) {
                if (!inNumber) result += 1;
                inNumber = true;
                inLatinWord = false;
            } else {
                inLatinWord = false;
                inNumber = false;
                if ("，,、：:".indexOf(codePoint) >= 0) result += 0.25;
                else if ("。！？!?；;".indexOf(codePoint) >= 0) result += 0.6;
            }
        }
        return Math.max(1, result);
    }

    private String buildAss(List<SubtitleSegment> segments) {
        VoiceReplyProperties.Video video = properties.getVideo();
        String font = video.getSubtitleFontFamily().replace(',', ' ').trim();
        StringBuilder ass = new StringBuilder()
                .append("[Script Info]\nScriptType: v4.00+\nPlayResX: ").append(video.getWidth())
                .append("\nPlayResY: ").append(video.getHeight())
                .append("\nWrapStyle: 2\nScaledBorderAndShadow: yes\n\n[V4+ Styles]\n")
                .append("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n")
                .append("Style: Default,").append(font).append(',').append(video.getSubtitleFontSize())
                .append(",&H00FFFFFF,&H000000FF,&H00000000,&H64000000,0,0,0,0,100,100,0,0,1,3,0,5,64,64,80,1\n\n[Events]\n")
                .append("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n");
        for (SubtitleSegment segment : segments) {
            ass.append("Dialogue: 0,").append(assTime(segment.startMs())).append(',').append(assTime(segment.endMs()))
                    .append(",Default,,0,0,0,,").append(escapeAss(segment.text())).append('\n');
        }
        return ass.toString();
    }

    private String assTime(long milliseconds) {
        long centiseconds = milliseconds / 10;
        long hours = centiseconds / 360_000;
        long minutes = (centiseconds / 6_000) % 60;
        long seconds = (centiseconds / 100) % 60;
        long fraction = centiseconds % 100;
        return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", hours, minutes, seconds, fraction);
    }

    private String escapeAss(String value) {
        return value.replace("\\", "\\\\")
                .replace("{", "\\{")
                .replace("}", "\\}")
                .replace("\r\n", "\\N")
                .replace("\n", "\\N")
                .replaceAll("[\\p{Cntrl}&&[^\\n]]", "");
    }

    private String normalizeText(String text) {
        if (text == null) return "";
        return text.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("[\\p{Zs}\\t\\f]+", " ")
                .replaceAll("\\n+", "\n")
                .trim();
    }

    private void validateMp3PathAndHeader(Path path) {
        if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mp3")) {
            throw new IllegalArgumentException("stored audio must be MP3");
        }
        try (InputStream input = Files.newInputStream(path)) {
            byte[] header = input.readNBytes(3);
            boolean id3 = header.length >= 3 && header[0] == 'I' && header[1] == 'D' && header[2] == '3';
            boolean frameSync = header.length >= 2 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xE0) == 0xE0;
            if (!id3 && !frameSync) throw new IllegalArgumentException("stored audio is not MP3");
        } catch (IOException e) {
            throw new IllegalArgumentException("stored audio cannot be read", e);
        }
    }

    private void validateMp4HeaderAndSize(Path output) throws IOException {
        if (!Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": output file missing");
        }
        if (Files.size(output) > properties.getVideo().getMaxSize().toBytes()) {
            throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": output exceeds max size");
        }
        try (InputStream input = Files.newInputStream(output)) {
            byte[] header = input.readNBytes(12);
            if (header.length < 12 || header[4] != 'f' || header[5] != 't' || header[6] != 'y' || header[7] != 'p') {
                throw new IllegalStateException(ERROR_VALIDATION_FAILED + ": output is not MP4");
            }
        }
    }

    private void deleteTempDirectory(Path directory) {
        if (directory == null || !Files.exists(directory)) return;
        try (var paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    log.warn("Subtitle video temporary file cleanup failed");
                }
            });
        } catch (IOException ignored) {
            log.warn("Subtitle video temporary directory cleanup failed");
        }
    }

    public record SubtitleVideoResult(
            String storagePath,
            int durationMs,
            int width,
            int height,
            long sizeBytes,
            String sha256
    ) { }

    private record ProbeInfo(
            String formatName,
            String videoCodec,
            String audioCodec,
            String pixelFormat,
            int width,
            int height,
            long durationMs
    ) { }

    private record SubtitleSegment(long startMs, long endMs, String text) { }
}
