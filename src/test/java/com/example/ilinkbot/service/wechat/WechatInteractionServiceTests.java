package com.example.ilinkbot.service.wechat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.config.WechatInteractionProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.github.wechat.ilink.sdk.ILinkClient;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class WechatInteractionServiceTests {

    @Test
    void nativeVideoUsesSdkSendVideoWithEmptyCaption() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatInteractionService service = service(client);
        byte[] mp4 = minimalMp4();

        WechatInteractionService.VideoSendResult result = service.sendVideo(
                "user-1", mp4, "回答视频.mp4", 5_000, VoiceReplyProperties.VideoDeliveryMode.NATIVE
        );

        assertThat(result.accepted()).isTrue();
        assertThat(result.mode()).isEqualTo(WechatInteractionService.VideoSendMode.NATIVE_VIDEO);
        verify(client).sendVideo("user-1", mp4, "回答视频.mp4", 5_000, "");
        verify(client, never()).sendFile("user-1", mp4, "回答视频.mp4", "");
    }

    @Test
    void autoFallsBackToFileAttachmentWhenNativeVideoFails() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatInteractionService service = service(client);
        byte[] mp4 = minimalMp4();
        doThrow(new IOException("native failed"))
                .when(client).sendVideo("user-1", mp4, "回答视频.mp4", 5_000, "");

        WechatInteractionService.VideoSendResult result = service.sendVideo(
                "user-1", mp4, "回答视频.mp4", 5_000, VoiceReplyProperties.VideoDeliveryMode.AUTO
        );

        assertThat(result.accepted()).isTrue();
        assertThat(result.mode()).isEqualTo(WechatInteractionService.VideoSendMode.FILE_ATTACHMENT);
        verify(client).sendFile("user-1", mp4, "回答视频.mp4", "");
    }

    @Test
    void nativeModeDoesNotFallbackAndFileModeDoesNotTryNative() throws Exception {
        byte[] mp4 = minimalMp4();
        ILinkClient nativeClient = mock(ILinkClient.class);
        doThrow(new IOException("native failed"))
                .when(nativeClient).sendVideo("user-1", mp4, "回答视频.mp4", 5_000, "");
        assertThat(service(nativeClient).sendVideo(
                "user-1", mp4, "回答视频.mp4", 5_000, VoiceReplyProperties.VideoDeliveryMode.NATIVE
        ).accepted()).isFalse();
        verify(nativeClient, never()).sendFile("user-1", mp4, "回答视频.mp4", "");

        ILinkClient fileClient = mock(ILinkClient.class);
        assertThat(service(fileClient).sendVideo(
                "user-1", mp4, "回答视频.mp4", 5_000, VoiceReplyProperties.VideoDeliveryMode.FILE
        ).mode()).isEqualTo(WechatInteractionService.VideoSendMode.FILE_ATTACHMENT);
        verify(fileClient, never()).sendVideo("user-1", mp4, "回答视频.mp4", 5_000, "");
        verify(fileClient).sendFile("user-1", mp4, "回答视频.mp4", "");
    }

    @Test
    void autoReportsFailureWhenNativeAndFileDeliveryBothFail() throws Exception {
        byte[] mp4 = minimalMp4();
        ILinkClient client = mock(ILinkClient.class);
        doThrow(new IOException("native failed"))
                .when(client).sendVideo("user-1", mp4, "回答视频.mp4", 5_000, "");
        doThrow(new IOException("file failed"))
                .when(client).sendFile("user-1", mp4, "回答视频.mp4", "");

        WechatInteractionService.VideoSendResult result = service(client).sendVideo(
                "user-1", mp4, "回答视频.mp4", 5_000, VoiceReplyProperties.VideoDeliveryMode.AUTO
        );

        assertThat(result.accepted()).isFalse();
        assertThat(result.mode()).isEqualTo(WechatInteractionService.VideoSendMode.NONE);
        assertThat(result.errorCode()).isEqualTo("SEND_VIDEO_FILE_FAILED");
    }

    private WechatInteractionService service(ILinkClient client) {
        return new WechatInteractionService(
                client,
                mock(ChatMessagePersistenceService.class),
                new WechatInteractionProperties()
        );
    }

    private byte[] minimalMp4() {
        return new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '2'};
    }
}
