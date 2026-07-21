package com.example.ilinkbot.service.image;

import com.example.ilinkbot.service.wechat.WechatImageSendService;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.ImageGenerationModelClient;
import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.model.image.generation.GeneratedImage;
import com.example.ilinkbot.model.image.generation.GeneratedImageResult;
import com.example.ilinkbot.model.image.generation.ImageGenerationSubmitResult;
import com.example.ilinkbot.model.image.generation.ImageGenerationTaskResult;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ImageGenerationServiceTests {

    @Test
    void completeFlowDownloadsAndSendsOneImage() {
        ImageGenerationModelClient client = mock(ImageGenerationModelClient.class);
        WechatImageSendService sendService = mock(WechatImageSendService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationService service = spy(new ImageGenerationService(client, sendService, properties));
        GeneratedImage image = image();
        when(client.submit("一只猫", null, properties)).thenReturn(ImageGenerationSubmitResult.success("task-1", "PENDING", "request-1"));
        when(client.waitForCompletion("task-1", properties))
                .thenReturn(ImageGenerationTaskResult.success("task-1", "SUCCEEDED", List.of("https://example.com/generated.png"), "request-2"));
        doReturn(GeneratedImageResult.success(image)).when(service).downloadGeneratedImage("https://example.com/generated.png", properties);
        when(sendService.sendImage("user-1", image)).thenReturn(true);

        service.generateAndSend("user-1", "一只猫");

        verify(client, times(1)).submit("一只猫", null, properties);
        verify(client, times(1)).waitForCompletion("task-1", properties);
        verify(service, times(1)).downloadGeneratedImage("https://example.com/generated.png", properties);
        verify(sendService, times(1)).sendImage("user-1", image);
    }

    @Test
    void imageSendFailureFallsBackToTemporaryUrlWithoutResubmitting() {
        ImageGenerationModelClient client = mock(ImageGenerationModelClient.class);
        WechatImageSendService sendService = mock(WechatImageSendService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationService service = spy(new ImageGenerationService(client, sendService, properties));
        GeneratedImage image = image();
        when(client.submit("一只猫", null, properties)).thenReturn(ImageGenerationSubmitResult.success("task-1", "PENDING", "request-1"));
        when(client.waitForCompletion("task-1", properties))
                .thenReturn(ImageGenerationTaskResult.success("task-1", "SUCCEEDED", List.of(image.sourceUrl()), "request-2"));
        doReturn(GeneratedImageResult.success(image)).when(service).downloadGeneratedImage(image.sourceUrl(), properties);
        when(sendService.sendImage("user-1", image)).thenReturn(false);

        service.generateAndSend("user-1", "一只猫");

        verify(client, times(1)).submit("一只猫", null, properties);
        verify(sendService).sendText("user-1", "图片已经生成成功，但图片发送暂时失败。\n临时查看地址：" + image.sourceUrl());
    }

    @Test
    void authFailureSendsFriendlyText() {
        ImageGenerationModelClient client = mock(ImageGenerationModelClient.class);
        WechatImageSendService sendService = mock(WechatImageSendService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationService service = spy(new ImageGenerationService(client, sendService, properties));
        when(client.submit("一只猫", null, properties))
                .thenReturn(ImageGenerationSubmitResult.failure(ImageGenerationModelClient.ERROR_AUTH, "masked", "request-1"));

        service.generateAndSend("user-1", "一只猫");

        verify(sendService).sendText("user-1", "图片生成服务暂时不可用，请稍后再试。");
        verify(service, times(0)).downloadGeneratedImage(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    private ImageGenerationModelProperties properties() {
        ImageGenerationModelProperties properties = new ImageGenerationModelProperties();
        properties.setPollInterval(Duration.ofMillis(1));
        properties.setTaskTimeout(Duration.ofMillis(50));
        return properties;
    }

    private GeneratedImage image() {
        return new GeneratedImage(
                new byte[]{1, 2, 3},
                "png",
                "image/png",
                10,
                10,
                3,
                "https://example.com/generated.png"
        );
    }
}
