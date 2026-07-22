package com.example.ilinkbot.service.video;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.MediaStorageProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.service.voice.AudioProcessRunner;
import com.example.ilinkbot.storage.LocalMediaStorageService;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.StoredMedia;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.util.unit.DataSize;

class SubtitleVideoServiceTests {

    @TempDir
    Path directory;

    @Test
    void generatesValidatedVerticalMp4WithAssAndExplicitStreams() throws Exception {
        Fixture fixture = fixture(validVideoProbe());
        AtomicReference<List<String>> command = new AtomicReference<>();
        AtomicReference<String> ass = new AtomicReference<>();
        doAnswer(invocation -> {
            List<String> args = invocation.getArgument(0);
            Path workingDirectory = invocation.getArgument(3);
            command.set(args);
            ass.set(Files.readString(workingDirectory.resolve("subtitles.ass")));
            Files.write(workingDirectory.resolve("output.mp4"), minimalMp4());
            return null;
        }).when(fixture.processRunner()).run(any(), any(Duration.class), anyString(), any(Path.class));

        SubtitleVideoService.SubtitleVideoResult result = fixture.service().generate(
                "第一句。第二句包含\\反斜杠和{大括号}！",
                fixture.audio().relativeStoragePath()
        );

        assertThat(result.storagePath()).matches("\\d{4}-\\d{2}-\\d{2}/video/[0-9a-f-]+\\.mp4");
        assertThat(result.durationMs()).isEqualTo(5_000);
        assertThat(result.width()).isEqualTo(720);
        assertThat(result.height()).isEqualTo(1280);
        assertThat(command.get()).containsSubsequence("-map", "0:v:0", "-map", "1:a:0");
        assertThat(command.get()).contains("libx264", "aac", "yuv420p", "+faststart", "-shortest");
        assertThat(command.get()).containsSubsequence("-shortest", "-t", "5.000", "output.mp4");
        assertThat(command.get()).contains("color=c=0x202124:s=720x1280:r=25");
        assertThat(ass.get()).contains("第一句", "第二句包含\\\\反斜杠和\\{大括号\\}");
        assertThat(Files.readAllBytes(fixture.storage().resolveExisting(result.storagePath())))
                .containsExactly(minimalMp4());
    }

    @Test
    void rejectsEmptyUnsafeMissingAndNonMp3InputsBeforeFfmpeg() throws Exception {
        Fixture fixture = fixture(validVideoProbe());
        assertThatThrownBy(() -> fixture.service().generate("", fixture.audio().relativeStoragePath()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.service().generate("回答", "../outside.mp3"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.service().generate("回答", "missing.mp3"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.service().generate("回答", directory.resolve("absolute.mp3").toString()))
                .isInstanceOf(IllegalArgumentException.class);
        verify(fixture.processRunner(), never()).run(any(), any(Duration.class), anyString(), any(Path.class));
    }

    @Test
    void rejectsInvalidProbeResultsAndCleansTemporaryDirectory() throws Exception {
        Fixture fixture = fixture("""
                {"format":{"format_name":"mov,mp4","duration":"5.0"},"streams":[
                  {"codec_type":"video","codec_name":"vp9","width":720,"height":1280,"pix_fmt":"yuv420p"},
                  {"codec_type":"audio","codec_name":"aac"}
                ]}
                """);
        AtomicReference<Path> workingDirectory = new AtomicReference<>();
        doAnswer(invocation -> {
            Path work = invocation.getArgument(3);
            workingDirectory.set(work);
            Files.write(work.resolve("output.mp4"), minimalMp4());
            return null;
        }).when(fixture.processRunner()).run(any(), any(Duration.class), anyString(), any(Path.class));

        assertThatThrownBy(() -> fixture.service().generate("有效回答。", fixture.audio().relativeStoragePath()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VIDEO_VALIDATION_FAILED");
        assertThat(workingDirectory.get()).isNotNull();
        assertThat(Files.exists(workingDirectory.get())).isFalse();
    }

    @Test
    void preservesNewlinesAsSubtitleBoundaries() throws Exception {
        Fixture fixture = fixture(validVideoProbe());
        AtomicReference<String> ass = new AtomicReference<>();
        doAnswer(invocation -> {
            Path work = invocation.getArgument(3);
            ass.set(Files.readString(work.resolve("subtitles.ass")));
            Files.write(work.resolve("output.mp4"), minimalMp4());
            return null;
        }).when(fixture.processRunner()).run(any(), any(Duration.class), anyString(), any(Path.class));

        fixture.service().generate(
                "第一段内容足够长\n第二段内容也足够长",
                fixture.audio().relativeStoragePath()
        );

        assertThat(ass.get().lines().filter(line -> line.startsWith("Dialogue:"))).hasSize(2);
        assertThat(ass.get()).contains("第一段内容足够长", "第二段内容也足够长");
    }

    @ParameterizedTest
    @MethodSource("invalidVideoProbes")
    void rejectsMissingOrMismatchedOutputStreams(String probeJson) throws Exception {
        Fixture fixture = fixture(probeJson);
        doAnswer(invocation -> {
            Files.write(((Path) invocation.getArgument(3)).resolve("output.mp4"), minimalMp4());
            return null;
        }).when(fixture.processRunner()).run(any(), any(Duration.class), anyString(), any(Path.class));

        assertThatThrownBy(() -> fixture.service().generate("有效回答。", fixture.audio().relativeStoragePath()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VIDEO_VALIDATION_FAILED");
    }

    @Test
    void rejectsVideoLargerThanConfiguredLimit() throws Exception {
        Fixture fixture = fixture(validVideoProbe());
        fixture.properties().getVideo().setMaxSize(DataSize.ofBytes(8));
        doAnswer(invocation -> {
            Files.write(((Path) invocation.getArgument(3)).resolve("output.mp4"), minimalMp4());
            return null;
        }).when(fixture.processRunner()).run(any(), any(Duration.class), anyString(), any(Path.class));

        assertThatThrownBy(() -> fixture.service().generate("有效回答。", fixture.audio().relativeStoragePath()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("output exceeds max size");
    }

    @Test
    void rejectsOversizedAndDurationMismatchedVideo() throws Exception {
        Fixture fixture = fixture("""
                {"format":{"format_name":"mov,mp4","duration":"9.0"},"streams":[
                  {"codec_type":"video","codec_name":"h264","width":720,"height":1280,"pix_fmt":"yuv420p"},
                  {"codec_type":"audio","codec_name":"aac"}
                ]}
                """);
        doAnswer(invocation -> {
            Path work = invocation.getArgument(3);
            Files.write(work.resolve("output.mp4"), minimalMp4());
            return null;
        }).when(fixture.processRunner()).run(any(), any(Duration.class), anyString(), any(Path.class));

        assertThatThrownBy(() -> fixture.service().generate("有效回答。", fixture.audio().relativeStoragePath()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VIDEO_DURATION_MISMATCH");
    }

    private Fixture fixture(String videoProbeJson) throws Exception {
        MediaStorageProperties storageProperties = new MediaStorageProperties();
        storageProperties.setRootDirectory(directory.resolve("media").toString());
        LocalMediaStorageService storage = new LocalMediaStorageService(storageProperties);
        StoredMedia audio = storage.store(new MediaStorageRequest(
                new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0, 1, 2},
                MediaType.GENERATED_AUDIO,
                "audio/mpeg",
                Instant.parse("2026-07-22T00:00:00Z")
        ));
        VoiceReplyProperties properties = new VoiceReplyProperties();
        properties.getVideo().setEnabled(true);
        properties.getVideo().setBackgroundImage("classpath:/missing-background.png");
        AudioProcessRunner processRunner = mock(AudioProcessRunner.class);
        AtomicInteger probes = new AtomicInteger();
        when(processRunner.runForOutput(any(), any(Duration.class), anyString(), any(Path.class)))
                .thenAnswer(invocation -> probes.getAndIncrement() == 0 ? validAudioProbe() : videoProbeJson);
        SubtitleVideoService service = new SubtitleVideoService(
                properties,
                storage,
                processRunner,
                new ObjectMapper(),
                new DefaultResourceLoader()
        );
        return new Fixture(service, storage, processRunner, audio, properties);
    }

    private static Stream<Arguments> invalidVideoProbes() {
        return Stream.of(
                Arguments.of("""
                        {"format":{"format_name":"mov,mp4","duration":"5.0"},"streams":[
                          {"codec_type":"video","codec_name":"h264","width":720,"height":1280,"pix_fmt":"yuv420p"}
                        ]}
                        """),
                Arguments.of("""
                        {"format":{"format_name":"mov,mp4","duration":"5.0"},"streams":[
                          {"codec_type":"audio","codec_name":"aac"}
                        ]}
                        """),
                Arguments.of("""
                        {"format":{"format_name":"mov,mp4","duration":"5.0"},"streams":[
                          {"codec_type":"video","codec_name":"hevc","width":720,"height":1280,"pix_fmt":"yuv420p"},
                          {"codec_type":"audio","codec_name":"aac"}
                        ]}
                        """),
                Arguments.of("""
                        {"format":{"format_name":"mov,mp4","duration":"5.0"},"streams":[
                          {"codec_type":"video","codec_name":"h264","width":1080,"height":1920,"pix_fmt":"yuv420p"},
                          {"codec_type":"audio","codec_name":"aac"}
                        ]}
                        """),
                Arguments.of("""
                        {"format":{"format_name":"mov,mp4","duration":"5.0"},"streams":[
                          {"codec_type":"video","codec_name":"h264","width":720,"height":1280,"pix_fmt":"yuv444p"},
                          {"codec_type":"audio","codec_name":"aac"}
                        ]}
                        """),
                Arguments.of("""
                        {"format":{"format_name":"mov,mp4","duration":"0"},"streams":[
                          {"codec_type":"video","codec_name":"h264","width":720,"height":1280,"pix_fmt":"yuv420p"},
                          {"codec_type":"audio","codec_name":"aac"}
                        ]}
                        """)
        );
    }

    private String validAudioProbe() {
        return """
                {"format":{"format_name":"mp3","duration":"5.0"},"streams":[
                  {"codec_type":"audio","codec_name":"mp3"}
                ]}
                """;
    }

    private String validVideoProbe() {
        return """
                {"format":{"format_name":"mov,mp4,m4a,3gp,3g2,mj2","duration":"5.0"},"streams":[
                  {"codec_type":"video","codec_name":"h264","width":720,"height":1280,"pix_fmt":"yuv420p"},
                  {"codec_type":"audio","codec_name":"aac"}
                ]}
                """;
    }

    private byte[] minimalMp4() {
        return new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '2'};
    }

    private record Fixture(
            SubtitleVideoService service,
            LocalMediaStorageService storage,
            AudioProcessRunner processRunner,
            StoredMedia audio,
            VoiceReplyProperties properties
    ) { }
}
