package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.service.wechat.WechatVoiceSendService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class NativeVoiceEchoTestServiceTests {

    @Test
    void echoOriginalVoiceKeepsBytesAndInboundMetadata() throws Exception {
        VoiceReplyProperties properties = new VoiceReplyProperties();
        NativeVoiceTestContextStore store = new NativeVoiceTestContextStore(properties);
        ILinkClient client = mock(ILinkClient.class);
        WechatVoiceSendService voiceSendService = mock(WechatVoiceSendService.class);
        NativeVoiceEchoTestService service = new NativeVoiceEchoTestService(store, client, voiceSendService);
        byte[] original = new byte[]{9, 8, 7, 6};
        MessageItem item = voiceItem();
        when(client.downloadVoiceFromMessageItem(item)).thenReturn(original);
        when(voiceSendService.echoNativeVoice(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(byte[].class),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString()
        )).thenReturn(com.example.ilinkbot.model.voice.VoiceDeliveryResult.accepted(com.example.ilinkbot.model.voice.VoiceDeliveryMode.NATIVE_VOICE_EXPERIMENTAL));
        store.start("user-1");

        VoiceDeliveryResult result = service.echoOriginalVoice("user-1", item, "ctx-1", "msg-1");

        assertThat(result.apiAccepted()).isTrue();
        verify(voiceSendService).echoNativeVoice(
                org.mockito.ArgumentMatchers.argThat(context -> "ctx-1".equals(context.contextToken())),
                org.mockito.ArgumentMatchers.argThat(bytes -> Arrays.equals(original, bytes)),
                org.mockito.ArgumentMatchers.eq("echo.voice"),
                org.mockito.ArgumentMatchers.eq(3500),
                org.mockito.ArgumentMatchers.eq(16000),
                org.mockito.ArgumentMatchers.eq(6),
                org.mockito.ArgumentMatchers.eq(16),
                org.mockito.ArgumentMatchers.eq("转写")
        );
        assertThat(store.active("user-1")).isEmpty();
    }

    @Test
    void confirmationRecordsCapabilityOnlyAfterUserText() {
        VoiceReplyProperties properties = new VoiceReplyProperties();
        NativeVoiceTestContextStore store = new NativeVoiceTestContextStore(properties);

        assertThat(store.recordConfirmation("user-1", "收到了")).isPresent();
        assertThat(store.capability("user-1").name()).isEqualTo("SUPPORTED");
        assertThat(store.recordConfirmation("user-2", "没收到")).isPresent();
        assertThat(store.capability("user-2").name()).isEqualTo("NOT_RENDERED");
    }

    private MessageItem voiceItem() {
        VoiceItem voiceItem = new VoiceItem();
        voiceItem.setPlaytime(3500);
        voiceItem.setSample_rate(16000);
        voiceItem.setEncode_type(6);
        voiceItem.setBits_per_sample(16);
        voiceItem.setText("转写");
        MessageItem item = new MessageItem();
        item.setVoice_item(voiceItem);
        return item;
    }
}
