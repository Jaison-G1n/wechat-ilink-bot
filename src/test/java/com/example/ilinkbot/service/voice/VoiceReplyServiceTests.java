package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.service.chat.ChatService;
import com.example.ilinkbot.service.chat.LargeLanguageModelException;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.example.ilinkbot.service.wechat.WechatVoiceSendService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.TextToSpeechProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.model.audio.AudioTranscodeResult;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.model.voice.NativeVoiceCapability;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class VoiceReplyServiceTests {

    private static final String VOICE_PROCESSING_REPLY = "\u6b63\u5728\u751f\u6210\u8bed\u97f3\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002";

    private ThreadPoolTaskExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.initialize();
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void disabledTtsReturnsFriendlyMessageAndSkipsChat() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProperties tts = ttsProperties(false, "voice-1");
        VoiceReplyService service = service(chatService, mock(TextToSpeechService.class), mock(AudioTranscodeService.class),
                mock(WechatVoiceSendService.class), mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), tts, voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VoiceReplyService.TTS_DISABLED_REPLY);
        verify(chatService, never()).voiceChat(ArgumentMatchers.anyString());
    }

    @Test
    void missingVoiceIdReturnsFriendlyMessageAndSkipsTts() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        VoiceReplyService service = service(chatService, ttsService, mock(AudioTranscodeService.class),
                mock(WechatVoiceSendService.class), mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, ""), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
                mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
                ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
                capabilityStore, ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL), mock(BotUserPersistenceService.class));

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
                mock(ChatMessagePersistenceService.class), capabilityStore, ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

        String reply = service.answerCurrent(context("Introduce Java"));

        assertThat(reply).isEqualTo(VOICE_PROCESSING_REPLY);
        ArgumentCaptor<GeneratedAudio> audioCaptor = ArgumentCaptor.forClass(GeneratedAudio.class);
        ArgumentCaptor<String> fileNameCaptor = ArgumentCaptor.forClass(String.class);
        verify(voiceSendService, timeout(1000)).sendAudioFile(ArgumentMatchers.eq("user-1"), audioCaptor.capture(), fileNameCaptor.capture());
        assertThat(fileNameCaptor.getValue()).isEqualTo("Java\u4ecb\u7ecd.mp3");
        assertThat(audioCaptor.getValue().bytes()).containsExactly(mp3Audio.bytes());
    }

    @Test
    void normalVoiceReplyProducesProcessingNoticeMp3AndVideoConfirmationWithoutAiVoiceText() {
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
                mock(BotUserPersistenceService.class),
                interactionService
        );

        assertThat(service.answerCurrent(context("Introduce Java"))).isEqualTo(VOICE_PROCESSING_REPLY);

        verify(voiceSendService, timeout(1000).times(1)).sendAudioFile("user-1", mp3Audio, "Java\u4ecb\u7ecd.mp3");
        verify(voiceSendService, timeout(1000).times(1))
                .sendText("user-1", VoiceReplyService.VOICE_VIDEO_CONFIRMATION_REPLY);
        verify(voiceSendService, never()).sendText("user-1", "AI\u8bed\u97f3\u56de\u7b54");
        verify(voiceSendService, times(1)).sendText(ArgumentMatchers.eq("user-1"), ArgumentMatchers.anyString());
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
                mock(ChatMessagePersistenceService.class), mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
                mock(ChatMessagePersistenceService.class), capabilityStore, ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL), mock(BotUserPersistenceService.class));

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
                mock(WechatVoiceSendService.class), persistenceService, mock(NativeVoiceTestContextStore.class), ttsProperties(true, "voice-1"), voiceProperties(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT), mock(BotUserPersistenceService.class));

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
            VoiceReplyProperties voiceReplyProperties,
            BotUserPersistenceService botUserPersistenceService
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
                botUserPersistenceService,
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
            BotUserPersistenceService botUserPersistenceService,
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
                botUserPersistenceService,
                interactionService,
                executor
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
