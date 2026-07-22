package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.service.chat.ChatService;
import com.example.ilinkbot.service.chat.LargeLanguageModelException;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.video.SubtitleVideoService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.example.ilinkbot.service.wechat.WechatVoiceSendService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.TextToSpeechProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.db.service.MediaMetadataPersistenceService;
import com.example.ilinkbot.model.audio.AudioTranscodeResult;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.model.voice.NativeVoiceCapability;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class VoiceReplyServiceTests {

    private static final String VOICE_PROCESSING_REPLY = "\u6b63\u5728\u751f\u6210\u8bed\u97f3\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002";

    private ThreadPoolTaskExecutor executor;

    private ThreadPoolTaskExecutor videoExecutor;

    @TempDir
    Path tempDirectory;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.initialize();
        videoExecutor = new ThreadPoolTaskExecutor();
        videoExecutor.setCorePoolSize(1);
        videoExecutor.setMaxPoolSize(1);
        videoExecutor.setQueueCapacity(1);
        videoExecutor.initialize();
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
        videoExecutor.shutdown();
    }

    @Test
    void disabledTtsReturnsFriendlyMessageAndSkipsChat() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProperties tts = ttsProperties(false, "voice-1");
        VoiceReplyService service = service(chatService, mock(TextToSpeechService.class), mock(AudioTranscodeService.class),
                mock(WechatVoiceSendService.class), mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), tts, voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VoiceReplyService.TTS_DISABLED_REPLY);
        verify(chatService, never()).voiceChat(ArgumentMatchers.anyString());
    }

    @Test
    void missingVoiceIdReturnsFriendlyMessageAndSkipsTts() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        VoiceReplyService service = service(chatService, ttsService, mock(AudioTranscodeService.class),
                mock(WechatVoiceSendService.class), mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, ""), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VoiceReplyService.MISSING_VOICE_REPLY);
        verify(ttsService, never()).synthesize(ArgumentMatchers.anyString());
    }

    @Test
    void voiceLlmTimeoutStopsBeforeTtsTranscodeAndAudioFileSend() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);

        when(chatService.voiceChat("Introduce Java"))
                .thenThrow(new LargeLanguageModelException("LLM_TIMEOUT", "timeout"));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService, persistenceService,
                mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        verify(voiceSendService, timeout(1000).times(1)).sendText("user-1", VoiceReplyService.VOICE_LLM_TIMEOUT_REPLY);
        verify(ttsService, never()).synthesize(ArgumentMatchers.anyString());
        verify(transcodeService, never()).convertToPlayableMp3(ArgumentMatchers.any());
        verify(transcodeService, never()).normalizeForVoice(ArgumentMatchers.any());
        verify(transcodeService, never()).encodeToSilk(ArgumentMatchers.any());
        verify(voiceSendService, never()).sendAudioFile(ArgumentMatchers.anyString(), ArgumentMatchers.any(), ArgumentMatchers.anyString());
        verify(voiceSendService, never()).sendNativeVoice(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.anyString());
        verify(persistenceService, never()).saveOutboundText(ArgumentMatchers.anyString(), ArgumentMatchers.anyString());
    }

    @Test
    void nonTimeoutVoiceLlmFailureStopsBeforeTtsAndSendsTemporaryFailureOnce() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        when(chatService.voiceChat("Introduce Java"))
                .thenThrow(new LargeLanguageModelException("LLM_RATE_LIMITED", "rate limited"));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class),
                ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        assertThat(service.answerCurrent(context("Introduce Java"))).isEqualTo(VOICE_PROCESSING_REPLY);

        verify(voiceSendService, timeout(1000).times(1))
                .sendText("user-1", VoiceReplyService.VOICE_LLM_TEMPORARY_FAILURE_REPLY);
        verify(ttsService, never()).synthesize(ArgumentMatchers.anyString());
        verify(transcodeService, never()).convertToPlayableMp3(ArgumentMatchers.any());
        verify(voiceSendService, never()).sendAudioFile(ArgumentMatchers.anyString(), ArgumentMatchers.any(), ArgumentMatchers.anyString());
    }

    @Test
    void readTextUsesLiteralTextAndSkipsLargeLanguageModel() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();

        when(ttsService.synthesize("南京邮电大学")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(voiceSendService.sendAudioFile(ArgumentMatchers.eq("user-1"), ArgumentMatchers.eq(mp3Audio), ArgumentMatchers.anyString()))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.readText(context("南京邮电大学"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        verify(chatService, never()).voiceChat(ArgumentMatchers.anyString());
        verify(ttsService, timeout(1000)).synthesize("南京邮电大学");
        verify(transcodeService, timeout(1000)).convertToPlayableMp3(wavAudio);
        verify(voiceSendService, timeout(1000)).sendAudioFile("user-1", mp3Audio, "南京邮电大学.mp3");
    }

    @Test
    void notRenderedConvertsToMp3FileAndDoesNotCallSendVoice() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        NativeVoiceTestContextStore capabilityStore = mock(NativeVoiceTestContextStore.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();

        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wavAudio);
        when(capabilityStore.capability("user-1")).thenReturn(NativeVoiceCapability.NOT_RENDERED);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(voiceSendService.sendAudioFile(ArgumentMatchers.eq("user-1"), ArgumentMatchers.eq(mp3Audio), ArgumentMatchers.anyString()))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService, persistenceService,
                capabilityStore, ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        verify(ttsService, timeout(1000)).synthesize("Java is a programming language.");
        verify(transcodeService, timeout(1000)).convertToPlayableMp3(wavAudio);
        verify(voiceSendService, timeout(1000)).sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3");
        verify(voiceSendService, never()).sendNativeVoice(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.anyString());
        verify(transcodeService, never()).encodeToSilk(ArgumentMatchers.any());
    }

    @Test
    void audioFileModeFallsBackToTextWhenSendFileFails() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        NativeVoiceTestContextStore capabilityStore = mock(NativeVoiceTestContextStore.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();

        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(voiceSendService.sendAudioFile(ArgumentMatchers.eq("user-1"), ArgumentMatchers.eq(mp3Audio), ArgumentMatchers.anyString()))
                .thenReturn(VoiceDeliveryResult.failed(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT, VoiceDeliveryMode.TEXT_ONLY, "SEND_AUDIO_FILE_FAILED", "sendFile failed"));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), capabilityStore, ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        verify(voiceSendService, timeout(1000)).sendText("user-1", "Java is a programming language.");
        verify(voiceSendService, never()).sendNativeVoice(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.anyString());
    }

    @Test
    void audioFileModeUsesDynamicFileNameAndKeepsMp3BytesUnchanged() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();
        String answer = "Java is a programming language.";

        when(chatService.voiceChat("Introduce Java")).thenReturn(answer);
        when(ttsService.synthesize(answer)).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(voiceSendService.sendAudioFile(ArgumentMatchers.eq("user-1"), ArgumentMatchers.eq(mp3Audio), ArgumentMatchers.anyString()))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        ArgumentCaptor<GeneratedAudio> audioCaptor = ArgumentCaptor.forClass(GeneratedAudio.class);
        ArgumentCaptor<String> fileNameCaptor = ArgumentCaptor.forClass(String.class);
        verify(voiceSendService, timeout(1000)).sendAudioFile(ArgumentMatchers.eq("user-1"), audioCaptor.capture(), fileNameCaptor.capture());
        assertThat(fileNameCaptor.getValue()).isEqualTo("Java\u4ecb\u7ecd.mp3");
        assertThat(audioCaptor.getValue().bytes()).containsExactly(mp3Audio.bytes());
    }

    @Test
    void videoDisabledSendsOnlyProcessingNoticeAndMp3WithoutConfirmation() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        WechatInteractionService interactionService = mock(WechatInteractionService.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();

        when(interactionService.processingNotice(ProcessingKind.VOICE_REPLY)).thenReturn(VOICE_PROCESSING_REPLY);
        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(voiceSendService.sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3"))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));
        VoiceReplyService service = serviceWithInteraction(
                chatService,
                ttsService,
                transcodeService,
                voiceSendService,
                mock(ChatMessagePersistenceService.class),
                mock(NativeVoiceTestContextStore.class),
                ttsProperties(true, "voice-1"),
                voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT),
                interactionService
        );

        assertThat(service.answerCurrent(context("Introduce Java"))).isEqualTo(VOICE_PROCESSING_REPLY);

        verify(voiceSendService, timeout(1000).times(1)).sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3");
        verify(voiceSendService, never()).sendText("user-1", VoiceReplyService.VOICE_VIDEO_CONFIRMATION_REPLY);
        verify(voiceSendService, never()).sendText("user-1", "AI\u8bed\u97f3\u56de\u7b54");
        verify(voiceSendService, never()).sendText(ArgumentMatchers.eq("user-1"), ArgumentMatchers.anyString());
    }

    @Test
    void videoEnabledStoresMp3ThenConfirmationGeneratesAndSendsVideoWithoutRepeatingUpstreamCalls() throws Exception {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        MediaStorageService mediaStorageService = mock(MediaStorageService.class);
        MediaMetadataPersistenceService metadataService = mock(MediaMetadataPersistenceService.class);
        FollowUpConversationService followUpService = mock(FollowUpConversationService.class);
        WechatInteractionService interactionService = mock(WechatInteractionService.class);
        SubtitleVideoService subtitleVideoService = mock(SubtitleVideoService.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();
        StoredMedia storedAudio = new StoredMedia(
                "2026-07-22/audio/audio-id.mp3", "audio/mpeg", "mp3", mp3Audio.bytes().length,
                "audio-sha", null, null
        );
        byte[] mp4Bytes = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        Path mp4Path = Files.write(tempDirectory.resolve("video.mp4"), mp4Bytes);
        SubtitleVideoService.SubtitleVideoResult generatedVideo = new SubtitleVideoService.SubtitleVideoResult(
                "2026-07-22/video/video-id.mp4", 500, 720, 1280, mp4Bytes.length, "video-sha"
        );
        VoiceReplyProperties properties = voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        properties.getVideo().setEnabled(true);

        when(interactionService.processingNotice(ProcessingKind.VOICE_REPLY)).thenReturn(VOICE_PROCESSING_REPLY);
        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(persistenceService.saveOutboundText("user-1", "Java is a programming language."))
                .thenReturn(outboundMessage(41L, "Java is a programming language."));
        when(mediaStorageService.store(ArgumentMatchers.any(MediaStorageRequest.class))).thenReturn(storedAudio);
        when(voiceSendService.sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3"))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));
        when(followUpService.register(
                ArgumentMatchers.eq("user-1"),
                ArgumentMatchers.eq(FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION),
                ArgumentMatchers.any(VoiceReplyService.SubtitleVideoRequest.class),
                ArgumentMatchers.eq(properties.getVideo().getConfirmationTtl()),
                ArgumentMatchers.anyString(),
                ArgumentMatchers.anyList()
        )).thenReturn(VoiceReplyService.VOICE_VIDEO_CONFIRMATION_REPLY);
        when(subtitleVideoService.generate(
                "Java is a programming language.", storedAudio.relativeStoragePath()
        )).thenReturn(generatedVideo);
        when(mediaStorageService.resolveExisting(generatedVideo.storagePath())).thenReturn(mp4Path);
        when(interactionService.sendVideo(
                "user-1", mp4Bytes, "Java\u4ecb\u7ecd.mp4", 500, properties.getVideo().getDeliveryMode()
        )).thenReturn(WechatInteractionService.VideoSendResult.accepted(
                WechatInteractionService.VideoSendMode.NATIVE_VIDEO
        ));

        VoiceReplyService service = serviceWithVideo(
                chatService, ttsService, transcodeService, voiceSendService, persistenceService,
                properties, interactionService, mediaStorageService, metadataService,
                followUpService, subtitleVideoService
        );

        assertThat(service.answerCurrent(context("Introduce Java"))).isEqualTo(VOICE_PROCESSING_REPLY);

        verify(voiceSendService, timeout(1000)).sendText("user-1", VoiceReplyService.VOICE_VIDEO_CONFIRMATION_REPLY);
        ArgumentCaptor<VoiceReplyService.SubtitleVideoRequest> payloadCaptor =
                ArgumentCaptor.forClass(VoiceReplyService.SubtitleVideoRequest.class);
        @SuppressWarnings("rawtypes")
        ArgumentCaptor<List> optionsCaptor = ArgumentCaptor.forClass(List.class);
        verify(followUpService).register(
                ArgumentMatchers.eq("user-1"),
                ArgumentMatchers.eq(FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION),
                payloadCaptor.capture(),
                ArgumentMatchers.eq(properties.getVideo().getConfirmationTtl()),
                ArgumentMatchers.anyString(),
                optionsCaptor.capture()
        );
        assertThat(payloadCaptor.getValue().answerText()).isEqualTo("Java is a programming language.");
        assertThat(payloadCaptor.getValue().audioStoragePath()).isEqualTo(storedAudio.relativeStoragePath());
        assertThat(payloadCaptor.getValue().messageId()).isEqualTo(41L);
        assertThat(VoiceReplyService.SubtitleVideoRequest.class.getRecordComponents())
                .noneMatch(component -> component.getType() == byte[].class);

        InOrder order = inOrder(mediaStorageService, voiceSendService, metadataService, followUpService);
        order.verify(mediaStorageService).store(ArgumentMatchers.argThat(request ->
                request.mediaType() == MediaType.AUDIO
                        && java.util.Arrays.equals(request.bytes(), mp3Audio.bytes())));
        order.verify(voiceSendService).sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3");
        order.verify(metadataService).saveStoredMedia(
                41L, MediaType.AUDIO, storedAudio, mp3Audio.durationMs(), null, null, "mp3", null
        );
        order.verify(followUpService).register(
                ArgumentMatchers.eq("user-1"), ArgumentMatchers.anyString(),
                ArgumentMatchers.any(VoiceReplyService.SubtitleVideoRequest.class),
                ArgumentMatchers.any(), ArgumentMatchers.anyString(), ArgumentMatchers.anyList()
        );
        verify(chatService, times(1)).voiceChat("Introduce Java");
        verify(ttsService, times(1)).synthesize("Java is a programming language.");
        verify(transcodeService, times(1)).convertToPlayableMp3(wavAudio);

        @SuppressWarnings("unchecked")
        FollowUpConversationService.Option<VoiceReplyService.SubtitleVideoRequest> option =
                (FollowUpConversationService.Option<VoiceReplyService.SubtitleVideoRequest>) optionsCaptor.getValue().getFirst();
        assertThat(option.execution().apply("user-1", payloadCaptor.getValue()))
                .isEqualTo(VoiceReplyService.VIDEO_PROCESSING_REPLY);

        verify(subtitleVideoService, timeout(1000)).generate(
                "Java is a programming language.", storedAudio.relativeStoragePath()
        );
        verify(interactionService, timeout(1000)).sendVideo(
                "user-1", mp4Bytes, "Java\u4ecb\u7ecd.mp4", 500, properties.getVideo().getDeliveryMode()
        );
        verify(metadataService, timeout(1000)).saveStoredMedia(
                41L,
                MediaType.VIDEO,
                new StoredMedia(generatedVideo.storagePath(), "video/mp4", "mp4", mp4Bytes.length,
                        "video-sha", 720, 1280),
                500,
                720,
                1280,
                "aac",
                null
        );
        verify(chatService, times(1)).voiceChat("Introduce Java");
        verify(ttsService, times(1)).synthesize("Java is a programming language.");
        verify(transcodeService, times(1)).convertToPlayableMp3(wavAudio);
    }

    @Test
    void explicitSubtitleVideoRequestStartsVideoWithoutRegisteringConfirmation() throws Exception {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        MediaStorageService mediaStorageService = mock(MediaStorageService.class);
        MediaMetadataPersistenceService metadataService = mock(MediaMetadataPersistenceService.class);
        FollowUpConversationService followUpService = mock(FollowUpConversationService.class);
        SubtitleVideoService subtitleVideoService = mock(SubtitleVideoService.class);
        WechatInteractionService interactionService = mock(WechatInteractionService.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();
        StoredMedia storedAudio = new StoredMedia(
                "2026-07-22/audio/audio-id.mp3", "audio/mpeg", "mp3", mp3Audio.bytes().length,
                "audio-sha", null, null
        );
        byte[] mp4Bytes = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        Path mp4Path = Files.write(tempDirectory.resolve("explicit-video.mp4"), mp4Bytes);
        SubtitleVideoService.SubtitleVideoResult generatedVideo = new SubtitleVideoService.SubtitleVideoResult(
                "2026-07-22/video/video-id.mp4", 500, 720, 1280, mp4Bytes.length, "video-sha"
        );
        VoiceReplyProperties properties = voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        properties.getVideo().setEnabled(true);

        when(interactionService.processingNotice(ProcessingKind.VOICE_REPLY)).thenReturn(VOICE_PROCESSING_REPLY);
        when(chatService.voiceChat("杭州天气怎么样")).thenReturn("杭州今天多云。");
        when(ttsService.synthesize("杭州今天多云。")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(mediaStorageService.store(ArgumentMatchers.any(MediaStorageRequest.class))).thenReturn(storedAudio);
        when(voiceSendService.sendAudioFile("user-1", mp3Audio, "杭州今天多云.mp3"))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));
        when(subtitleVideoService.generate("杭州今天多云。", storedAudio.relativeStoragePath()))
                .thenReturn(generatedVideo);
        when(mediaStorageService.resolveExisting(generatedVideo.storagePath())).thenReturn(mp4Path);
        when(interactionService.sendVideo(
                "user-1", mp4Bytes, "杭州今天多云.mp4", 500, properties.getVideo().getDeliveryMode()
        )).thenReturn(WechatInteractionService.VideoSendResult.accepted(
                WechatInteractionService.VideoSendMode.NATIVE_VIDEO
        ));

        VoiceReplyService service = serviceWithVideo(
                chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), properties, interactionService,
                mediaStorageService, metadataService, followUpService, subtitleVideoService
        );

        assertThat(service.answerCurrent(context("杭州天气怎么样", true))).isEqualTo(VOICE_PROCESSING_REPLY);

        verify(voiceSendService, timeout(1000)).sendText("user-1", VoiceReplyService.VIDEO_PROCESSING_REPLY);
        verify(subtitleVideoService, timeout(1000)).generate("杭州今天多云。", storedAudio.relativeStoragePath());
        verify(followUpService, never()).register(
                ArgumentMatchers.anyString(), ArgumentMatchers.anyString(), ArgumentMatchers.any(),
                ArgumentMatchers.any(), ArgumentMatchers.anyString(), ArgumentMatchers.anyList()
        );
        verify(voiceSendService, never()).sendText("user-1", VoiceReplyService.VOICE_VIDEO_CONFIRMATION_REPLY);
    }

    @Test
    void videoStorageFailureStillSendsMp3AndDoesNotRegisterFollowUp() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        MediaStorageService mediaStorageService = mock(MediaStorageService.class);
        FollowUpConversationService followUpService = mock(FollowUpConversationService.class);
        WechatInteractionService interactionService = mock(WechatInteractionService.class);
        GeneratedAudio wavAudio = wavAudio();
        GeneratedAudio mp3Audio = mp3Audio();
        VoiceReplyProperties properties = voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        properties.getVideo().setEnabled(true);

        when(interactionService.processingNotice(ProcessingKind.VOICE_REPLY)).thenReturn(VOICE_PROCESSING_REPLY);
        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenReturn(mp3Audio);
        when(mediaStorageService.store(ArgumentMatchers.any(MediaStorageRequest.class)))
                .thenThrow(new IllegalStateException("disk unavailable"));
        when(voiceSendService.sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3"))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        VoiceReplyService service = serviceWithVideo(
                chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), properties, interactionService,
                mediaStorageService, mock(MediaMetadataPersistenceService.class), followUpService,
                mock(SubtitleVideoService.class)
        );

        assertThat(service.answerCurrent(context("Introduce Java"))).isEqualTo(VOICE_PROCESSING_REPLY);

        verify(voiceSendService, timeout(1000)).sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3");
        verify(followUpService, never()).register(
                ArgumentMatchers.anyString(), ArgumentMatchers.anyString(), ArgumentMatchers.any(),
                ArgumentMatchers.any(), ArgumentMatchers.anyString(), ArgumentMatchers.anyList()
        );
        verify(voiceSendService, never()).sendText("user-1", VoiceReplyService.VOICE_VIDEO_CONFIRMATION_REPLY);
    }

    @Test
    void videoDeliveryFailureUsesExplicitAudioStillAvailableReplyEvenWhenCleanupFails() throws Exception {
        VoiceReplyProperties properties = voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT);
        properties.getVideo().setEnabled(true);
        MediaStorageService mediaStorageService = mock(MediaStorageService.class);
        SubtitleVideoService subtitleVideoService = mock(SubtitleVideoService.class);
        WechatInteractionService interactionService = mock(WechatInteractionService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        byte[] mp4Bytes = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        Path mp4Path = Files.write(tempDirectory.resolve("failed-video.mp4"), mp4Bytes);
        SubtitleVideoService.SubtitleVideoResult result = new SubtitleVideoService.SubtitleVideoResult(
                "2026-07-22/video/failed.mp4", 500, 720, 1280, mp4Bytes.length, "video-sha"
        );
        when(subtitleVideoService.generate("answer", "2026-07-22/audio/audio.mp3")).thenReturn(result);
        when(mediaStorageService.resolveExisting(result.storagePath())).thenReturn(mp4Path);
        when(interactionService.sendVideo(
                "user-1", mp4Bytes, "answer.mp4", 500, properties.getVideo().getDeliveryMode()
        )).thenReturn(WechatInteractionService.VideoSendResult.failed("SEND_VIDEO_FILE_FAILED"));
        org.mockito.Mockito.doThrow(new IllegalStateException("cleanup failed"))
                .when(mediaStorageService).delete(result.storagePath());
        VoiceReplyService service = serviceWithVideo(
                mock(ChatService.class), mock(TextToSpeechService.class), mock(AudioTranscodeService.class),
                voiceSendService, mock(ChatMessagePersistenceService.class), properties, interactionService,
                mediaStorageService, mock(MediaMetadataPersistenceService.class),
                mock(FollowUpConversationService.class), subtitleVideoService
        );

        service.generateAndSendSubtitleVideo(
                "user-1",
                new VoiceReplyService.SubtitleVideoRequest(
                        "answer", "2026-07-22/audio/audio.mp3", 41L, Instant.now()
                )
        );

        verify(voiceSendService).sendText("user-1", VoiceReplyService.VIDEO_SEND_FAILED_REPLY);
        verify(voiceSendService, never()).sendText("user-1", VoiceReplyService.VIDEO_GENERATION_FAILED_REPLY);
    }

    @Test
    void audioFileModeFallsBackToTextWhenMp3ConversionFails() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        GeneratedAudio wavAudio = wavAudio();

        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wavAudio);
        when(transcodeService.convertToPlayableMp3(wavAudio)).thenThrow(new IllegalStateException("AUDIO_FFMPEG_FAILED"));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        verify(voiceSendService, timeout(1000)).sendText("user-1", VoiceReplyService.TRANSCODE_FAILED_REPLY + "\n\nJava is a programming language.");
        verify(voiceSendService, never()).sendAudioFile(ArgumentMatchers.anyString(), ArgumentMatchers.any(), ArgumentMatchers.anyString());
    }

    @Test
    void nativeModeStillUsesSilkWhenCapabilityIsNotKnown() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        NativeVoiceTestContextStore capabilityStore = mock(NativeVoiceTestContextStore.class);
        GeneratedAudio audio = wavAudio();
        AudioTranscodeResult normalized = new AudioTranscodeResult(minimalWav(), 24000, 16, 1, 500);
        GeneratedVoice voice = new GeneratedVoice(new byte[]{3, 4}, "reply.silk", "silk", "audio/silk", 500, 24000, 6, 16, 1);

        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(audio);
        when(capabilityStore.capability("user-1")).thenReturn(NativeVoiceCapability.UNKNOWN);
        when(transcodeService.normalizeForVoice(audio)).thenReturn(normalized);
        when(transcodeService.encodeToSilk(normalized)).thenReturn(voice);
        when(voiceSendService.sendNativeVoice(ArgumentMatchers.any(), ArgumentMatchers.eq(voice), ArgumentMatchers.eq("Java is a programming language.")))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL));
        VoiceReplyService service = service(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), capabilityStore, ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        verify(transcodeService, timeout(1000)).encodeToSilk(normalized);
        verify(voiceSendService, timeout(1000)).sendNativeVoice(ArgumentMatchers.argThat(ctx -> "ctx-1".equals(ctx.contextToken())), ArgumentMatchers.eq(voice), ArgumentMatchers.eq("Java is a programming language."));
    }

    @Test
    void readLastReplyOnlyUsesCurrentUsersLatestOutboundText() {
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        when(persistenceService.findLatestOutboundText("user-1")).thenReturn(Optional.<ChatMessageRecord>empty());
        VoiceReplyService service = service(mock(ChatService.class), ttsService, mock(AudioTranscodeService.class),
                mock(WechatVoiceSendService.class), persistenceService, mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        String reply = service.readLastReply(context("Read last reply"));

        assertThat(reply).isEqualTo(VoiceReplyService.NO_LAST_REPLY);
        verify(ttsService, never()).synthesize(ArgumentMatchers.anyString());
    }

    private VoiceReplyService service(
            ChatService chatService,
            TextToSpeechService textToSpeechService,
            AudioTranscodeService audioTranscodeService,
            WechatVoiceSendService wechatVoiceSendService,
            ChatMessagePersistenceService persistenceService,
            NativeVoiceTestContextStore nativeVoiceTestContextStore,
            TextToSpeechProperties ttsProperties,
            VoiceReplyProperties voiceReplyProperties
    ) {
        return new VoiceReplyService(
                chatService,
                textToSpeechService,
                audioTranscodeService,
                wechatVoiceSendService,
                persistenceService,
                nativeVoiceTestContextStore,
                ttsProperties,
                voiceReplyProperties,
                executor
        );
    }

    private VoiceReplyService serviceWithInteraction(
            ChatService chatService,
            TextToSpeechService textToSpeechService,
            AudioTranscodeService audioTranscodeService,
            WechatVoiceSendService wechatVoiceSendService,
            ChatMessagePersistenceService persistenceService,
            NativeVoiceTestContextStore nativeVoiceTestContextStore,
            TextToSpeechProperties ttsProperties,
            VoiceReplyProperties voiceReplyProperties,
            WechatInteractionService interactionService
    ) {
        return new VoiceReplyService(
                chatService,
                textToSpeechService,
                audioTranscodeService,
                wechatVoiceSendService,
                persistenceService,
                nativeVoiceTestContextStore,
                ttsProperties,
                voiceReplyProperties,
                interactionService,
                executor
        );
    }

    private VoiceReplyService serviceWithVideo(
            ChatService chatService,
            TextToSpeechService textToSpeechService,
            AudioTranscodeService audioTranscodeService,
            WechatVoiceSendService voiceSendService,
            ChatMessagePersistenceService persistenceService,
            VoiceReplyProperties properties,
            WechatInteractionService interactionService,
            MediaStorageService mediaStorageService,
            MediaMetadataPersistenceService metadataService,
            FollowUpConversationService followUpService,
            SubtitleVideoService subtitleVideoService
    ) {
        return new VoiceReplyService(
                chatService, textToSpeechService, audioTranscodeService, voiceSendService, persistenceService,
                mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), properties,
                interactionService, mediaStorageService, metadataService, followUpService, subtitleVideoService,
                executor, videoExecutor
        );
    }

    private ChatMessageRecord outboundMessage(long id, String content) {
        return new ChatMessageRecord(
                id, 1L, null, com.example.ilinkbot.db.enums.MessageDirection.OUTBOUND,
                com.example.ilinkbot.db.enums.ChatMessageType.TEXT, content,
                com.example.ilinkbot.db.enums.MessageStatus.SENT, null, OffsetDateTime.now()
        );
    }

    private TextToSpeechProperties ttsProperties(boolean enabled, String voiceId) {
        TextToSpeechProperties properties = new TextToSpeechProperties();
        properties.setEnabled(enabled);
        properties.setApiKey("fake-key");
        properties.getModel().setVoiceId(voiceId);
        return properties;
    }

    private VoiceReplyProperties voiceProperties(VoiceDeliveryMode deliveryMode) {
        VoiceReplyProperties properties = new VoiceReplyProperties();
        properties.setDeliveryMode(deliveryMode);
        return properties;
    }

    private VoiceReplyRequestContext context(String text) {
        return new VoiceReplyRequestContext("user-1", "ctx-1", text, Instant.now(), "msg-1");
    }

    private VoiceReplyRequestContext context(String text, boolean subtitleVideoRequested) {
        return new VoiceReplyRequestContext(
                "user-1", "ctx-1", text, Instant.now(), "msg-1", subtitleVideoRequested
        );
    }

    private GeneratedAudio wavAudio() {
        return new GeneratedAudio(minimalWav(), "wav", "audio/wav", 24000, 500, 1, 16, "tts-model", "vo****id");
    }

    private GeneratedAudio mp3Audio() {
        return new GeneratedAudio(new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0, 1, 2}, "mp3", "audio/mpeg", null, 500, 1, null, "tts-model", "vo****id");
    }

    private byte[] minimalWav() {
        return new byte[]{
                'R', 'I', 'F', 'F', 36, 0, 0, 0, 'W', 'A', 'V', 'E',
                'f', 'm', 't', ' ', 16, 0, 0, 0, 1, 0, 1, 0,
                (byte) 0xC0, 0x5D, 0, 0, (byte) 0x80, (byte) 0xBB, 0, 0,
                2, 0, 16, 0, 'd', 'a', 't', 'a', 0, 0, 0, 0
        };
    }
}
