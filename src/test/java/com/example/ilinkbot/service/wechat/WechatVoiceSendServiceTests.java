package com.example.ilinkbot.service.wechat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.Test;

class WechatVoiceSendServiceTests {
    @Test
    void sendsRealMp3AsFile() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        GeneratedAudio audio = new GeneratedAudio(new byte[]{'I', 'D', '3', 4}, "mp3", "audio/mpeg", null, 1000, 1, null, "tts", "voice");
        assertThat(new WechatVoiceSendService(client).sendAudioFile("user-1", audio, "\u56de\u7b54.mp3").apiAccepted()).isTrue();
        verify(client).sendFile("user-1", audio.bytes(), "\u56de\u7b54.mp3", WechatVoiceSendService.AUDIO_FILE_DESCRIPTION);
    }

    @Test
    void rejectsSilkBytesRenamedAsMp3() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        GeneratedAudio audio = new GeneratedAudio(new byte[]{'#', '!', 'S', 'I', 'L', 'K'}, "mp3", "audio/mpeg", null, 1000, 1, null, "tts", "voice");
        assertThat(new WechatVoiceSendService(client).sendAudioFile("user-1", audio).apiAccepted()).isFalse();
        verify(client, never()).sendFile(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }
}
