package com.example.ilinkbot.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.AudioModelClient;
import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.model.audio.AudioAnalysisResult;
import com.example.ilinkbot.model.audio.AudioDownloadResult;
import com.example.ilinkbot.model.audio.AudioPayload;
import com.example.ilinkbot.router.TextMessageRouter;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.audio.AudioMessageService;
import com.example.ilinkbot.service.voice.NativeVoiceEchoTestService;
import com.example.ilinkbot.service.wechat.WechatImageSendService;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class AudioMessageHandlerTests {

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
    void voiceTranscriptUsesTextRouter() {
        TextMessageRouter router = mock(TextMessageRouter.class);
        AudioMessageService audioMessageService = mock(AudioMessageService.class);
        AudioMessageHandler handler = handler(router, audioMessageService, mock(AudioModelClient.class), executor);
        when(router.route("user-1", "你好")).thenReturn(TextRouteResult.handled("你好呀"));

        String reply = handler.handle("user-1", voiceItem("你好"));

        assertThat(reply).isEqualTo("你好呀");
        verify(router).route("user-1", "你好");
        verify(audioMessageService, never()).download(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void pendingInstructionMakesNextVoiceUseRawAudio() {
        TextMessageRouter router = mock(TextMessageRouter.class);
        AudioMessageService audioMessageService = mock(AudioMessageService.class);
        AudioModelClient audioModelClient = mock(AudioModelClient.class);
        WechatImageSendService outbound = mock(WechatImageSendService.class);
        AudioMessageHandler handler = handler(router, audioMessageService, audioModelClient, outbound, executor);
        MessageItem first = voiceItem("评价我下一段唱歌");
        MessageItem second = voiceItem("啦啦啦");
        AudioPayload payload = new AudioPayload(new byte[]{1, 2}, "mp3", "audio/mp3", 1000, 16000, 2);
        when(audioMessageService.download("user-1", second)).thenReturn(AudioDownloadResult.success(payload));
        when(audioModelClient.analyze(org.mockito.ArgumentMatchers.eq(payload), org.mockito.ArgumentMatchers.eq("评价我下一段唱歌"),
                org.mockito.ArgumentMatchers.any(AudioProperties.class))).thenReturn(AudioAnalysisResult.success("音准不错"));

        assertThat(handler.handle("user-1", first)).contains("下一段语音");
        assertThat(handler.handle("user-1", second)).contains("正在听");

        verify(audioModelClient, timeout(1000)).analyze(org.mockito.ArgumentMatchers.eq(payload),
                org.mockito.ArgumentMatchers.eq("评价我下一段唱歌"), org.mockito.ArgumentMatchers.any(AudioProperties.class));
        verify(outbound, timeout(1000)).sendText("user-1", "音准不错");
        verify(router, never()).route("user-1", "啦啦啦");
    }

    @Test
    void nativeVoiceEchoSkipsRouterAndModels() {
        TextMessageRouter router = mock(TextMessageRouter.class);
        AudioMessageService audioMessageService = mock(AudioMessageService.class);
        AudioModelClient audioModelClient = mock(AudioModelClient.class);
        NativeVoiceEchoTestService echoTestService = mock(NativeVoiceEchoTestService.class);
        when(echoTestService.hasActive("user-1")).thenReturn(true);
        AudioMessageHandler handler = handler(router, audioMessageService, audioModelClient, mock(WechatImageSendService.class), echoTestService, executor);
        MessageItem item = voiceItem("测试语音");

        String reply = handler.handle("user-1", item, "ctx-1", "msg-1");

        assertThat(reply).isEmpty();
        verify(echoTestService).echoOriginalVoice("user-1", item, "ctx-1", "msg-1");
        verify(router, never()).route(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        verify(audioMessageService, never()).download(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
        verify(audioModelClient, never()).analyze(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectedAudioExecutorReturnsBusyReply() {
        ThreadPoolTaskExecutor rejected = mock(ThreadPoolTaskExecutor.class);
        org.mockito.Mockito.doThrow(new TaskRejectedException("full"))
                .when(rejected)
                .execute(org.mockito.ArgumentMatchers.any(Runnable.class));
        AudioMessageHandler handler = handler(mock(TextMessageRouter.class), mock(AudioMessageService.class),
                mock(AudioModelClient.class), rejected);

        String reply = handler.handle("user-1", voiceItem("评价我唱歌"));

        assertThat(reply).isEqualTo("现在语音任务有点多，请稍后再试一次。");
    }

    private AudioMessageHandler handler(
            TextMessageRouter router,
            AudioMessageService audioMessageService,
            AudioModelClient audioModelClient,
            ThreadPoolTaskExecutor executor
    ) {
        return handler(router, audioMessageService, audioModelClient, mock(WechatImageSendService.class), executor);
    }

    private AudioMessageHandler handler(
            TextMessageRouter router,
            AudioMessageService audioMessageService,
            AudioModelClient audioModelClient,
            WechatImageSendService outbound,
            ThreadPoolTaskExecutor executor
    ) {
        return handler(router, audioMessageService, audioModelClient, outbound, mock(NativeVoiceEchoTestService.class), executor);
    }

    private AudioMessageHandler handler(
            TextMessageRouter router,
            AudioMessageService audioMessageService,
            AudioModelClient audioModelClient,
            WechatImageSendService outbound,
            NativeVoiceEchoTestService nativeVoiceEchoTestService,
            ThreadPoolTaskExecutor executor
    ) {
        AudioProperties properties = audioProperties();
        return new AudioMessageHandler(
                properties,
                new AudioIntentDetector(properties),
                audioMessageService,
                audioModelClient,
                outbound,
                router,
                nativeVoiceEchoTestService,
                executor
        );
    }

    private AudioProperties audioProperties() {
        AudioProperties properties = new AudioProperties();
        properties.setPendingContextTtl(Duration.ofMinutes(5));
        return properties;
    }

    private MessageItem voiceItem(String text) {
        VoiceItem voiceItem = new VoiceItem();
        voiceItem.setText(text);
        voiceItem.setPlaytime(1000);
        voiceItem.setSample_rate(16000);
        voiceItem.setEncode_type(2);
        MessageItem item = new MessageItem();
        item.setVoice_item(voiceItem);
        return item;
    }
}
