package com.example.ilinkbot.service.wechat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;
import com.example.ilinkbot.model.voice.VoiceDeliveryMode;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.github.wechat.ilink.sdk.ILinkClient;
import java.io.IOException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

class WechatVoiceSendServiceTests {

    @Test
    void sendNativeVoiceUsesAdvancedSdkSignature() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatVoiceSendService service = new WechatVoiceSendService(client);
        byte[] bytes = new byte[]{1, 2, 3};
        GeneratedVoice voice = new GeneratedVoice(bytes, "reply.silk", "silk", "audio/silk", 1234, 24000, 6, 16, 1);
        VoiceReplyRequestContext context = new VoiceReplyRequestContext("user-1", "ctx-1", "hi", Instant.now(), "msg-1");

        VoiceDeliveryResult result = service.sendNativeVoice(context, voice, "hello");

        assertThat(result.apiAccepted()).isTrue();
        verify(client).sendVoice("user-1", bytes, "reply.silk", 1234, 24000, "ctx-1", 6, 16, "hello");
    }

    @Test
    void sendAudioFileUsesSdkSendFileWithProvidedMp3NameAndEmptyDescription() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatVoiceSendService service = new WechatVoiceSendService(client);
        byte[] mp3Bytes = new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0, 1, 2};
        GeneratedAudio audio = new GeneratedAudio(mp3Bytes, "mp3", "audio/mpeg", null, 1000, 1, null, "tts-model", "voice");

        VoiceDeliveryResult result = service.sendAudioFile("user-1", audio, "南京邮电大学介绍.mp3");

        ArgumentCaptor<byte[]> bytesCaptor = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<String> fileNameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> descriptionCaptor = ArgumentCaptor.forClass(String.class);
        verify(client).sendFile(ArgumentMatchers.eq("user-1"), bytesCaptor.capture(), fileNameCaptor.capture(), descriptionCaptor.capture());
        assertThat(result.apiAccepted()).isTrue();
        assertThat(bytesCaptor.getValue()).startsWith('I', 'D', '3');
        assertThat(fileNameCaptor.getValue()).isEqualTo("南京邮电大学介绍.mp3");
        assertThat(descriptionCaptor.getValue()).isEmpty();
    }

    @Test
    void sendAudioFileRejectsSilkBytesRenamedToMp3() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatVoiceSendService service = new WechatVoiceSendService(client);
        GeneratedAudio fakeMp3 = new GeneratedAudio(new byte[]{'#', '!', 'S', 'I', 'L', 'K'}, "mp3", "audio/mpeg", null, 1000, 1, null, "tts-model", "voice");

        VoiceDeliveryResult result = service.sendAudioFile("user-1", fakeMp3);

        assertThat(result.apiAccepted()).isFalse();
        verify(client, never()).sendFile(ArgumentMatchers.anyString(), ArgumentMatchers.any(), ArgumentMatchers.anyString(), ArgumentMatchers.anyString());
    }

    @Test
    void sendAudioFileReturnsFailureWhenSdkSendFileFails() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatVoiceSendService service = new WechatVoiceSendService(client);
        GeneratedAudio audio = new GeneratedAudio(new byte[]{'I', 'D', '3', 1}, "mp3", "audio/mpeg", null, 1000, 1, null, "tts-model", "voice");
        doThrow(new IOException("boom")).when(client).sendFile(ArgumentMatchers.eq("user-1"), ArgumentMatchers.any(), ArgumentMatchers.anyString(), ArgumentMatchers.eq(WechatVoiceSendService.AUDIO_FILE_DESCRIPTION));

        VoiceDeliveryResult result = service.sendAudioFile("user-1", audio);

        assertThat(result.apiAccepted()).isFalse();
        assertThat(result.fallbackMode()).isEqualTo(VoiceDeliveryMode.TEXT_ONLY);
    }
}
