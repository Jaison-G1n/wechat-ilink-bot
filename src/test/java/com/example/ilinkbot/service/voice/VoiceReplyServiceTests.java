package com.example.ilinkbot.service.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.TextToSpeechProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.service.chat.ChatService;
import com.example.ilinkbot.service.wechat.WechatVoiceSendService;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class VoiceReplyServiceTests {
    private ThreadPoolTaskExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.initialize();
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void disabledTtsSkipsModelCall() {
        ChatService chatService = mock(ChatService.class);
        String reply = service(chatService, mock(TextToSpeechService.class), mock(AudioTranscodeService.class),
                mock(WechatVoiceSendService.class), ttsProperties(false, "voice-1")).answerCurrent(context("Introduce Java"));
        assertThat(reply).isEqualTo(VoiceReplyService.TTS_DISABLED_REPLY);
        verify(chatService, never()).voiceChat(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void voiceReplyAlwaysConvertsAndSendsMp3() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechService ttsService = mock(TextToSpeechService.class);
        AudioTranscodeService transcodeService = mock(AudioTranscodeService.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        GeneratedAudio wav = new GeneratedAudio(new byte[]{1, 2}, "wav", "audio/wav", 24000, 500, 1, 16, "tts", "voice");
        GeneratedAudio mp3 = new GeneratedAudio(new byte[]{'I', 'D', '3', 4}, "mp3", "audio/mpeg", null, 500, 1, null, "tts", "voice");
        when(chatService.voiceChat("Introduce Java")).thenReturn("Java is a programming language.");
        when(ttsService.synthesize("Java is a programming language.")).thenReturn(wav);
        when(transcodeService.convertToPlayableMp3(wav)).thenReturn(mp3);
        when(voiceSendService.sendAudioFile("user-1", mp3, "Java\u4ecb\u7ecd.mp3"))
                .thenReturn(VoiceDeliveryResult.accepted(VoiceDeliveryMode.AUDIO_FILE_AND_TEXT));

        assertThat(service(chatService, ttsService, transcodeService, voiceSendService, ttsProperties(true, "voice-1"))
                .answerCurrent(context("Introduce Java"))).contains("\u6b63\u5728\u751f\u6210\u8bed\u97f3");
        verify(voiceSendService, org.mockito.Mockito.timeout(1000)).sendAudioFile("user-1", mp3, "Java\u4ecb\u7ecd.mp3");
    }

    private VoiceReplyService service(ChatService chatService, TextToSpeechService ttsService,
                                      AudioTranscodeService transcodeService, WechatVoiceSendService voiceSendService,
                                      TextToSpeechProperties ttsProperties) {
        return new VoiceReplyService(chatService, ttsService, transcodeService, voiceSendService,
                mock(ChatMessagePersistenceService.class), ttsProperties, new VoiceReplyProperties(), executor);
    }

    private TextToSpeechProperties ttsProperties(boolean enabled, String voiceId) {
        TextToSpeechProperties properties = new TextToSpeechProperties();
        properties.setEnabled(enabled);
        properties.getModel().setVoiceId(voiceId);
        return properties;
    }

    private VoiceReplyRequestContext context(String text) {
        return new VoiceReplyRequestContext("user-1", "ctx-1", text, Instant.now(), "msg-1");
    }
}
