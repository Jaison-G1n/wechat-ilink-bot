package com.example.ilinkbot.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.example.ilinkbot.client.AudioModelClient;
import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.router.TextMessageRouter;
import com.example.ilinkbot.service.audio.AudioMessageService;
import com.example.ilinkbot.service.wechat.WechatImageSendService;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class AudioMessageHandlerTests {
    @Test
    void disabledAudioReturnsFriendlyReply() {
        AudioProperties properties = new AudioProperties();
        properties.setEnabled(false);
        AudioMessageHandler handler = new AudioMessageHandler(properties, new AudioIntentDetector(properties),
                mock(AudioMessageService.class), mock(AudioModelClient.class), mock(WechatImageSendService.class),
                mock(TextMessageRouter.class), new ThreadPoolTaskExecutor());
        assertThat(handler.handle("user-1", null)).isEqualTo("\u8bed\u97f3\u529f\u80fd\u6682\u65f6\u6ca1\u6709\u5f00\u542f\u3002");
    }
}
