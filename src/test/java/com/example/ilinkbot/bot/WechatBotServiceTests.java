package com.example.ilinkbot.bot;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.handler.AudioMessageHandler;
import com.example.ilinkbot.handler.ImageMessageHandler;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.model.image.ImageDownloadResult;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.router.TextMessageRouter;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.image.ImageMessageService;
import com.example.ilinkbot.service.image.VisionService;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.ImageItem;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.TextItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class WechatBotServiceTests {

    @Test
    void imageMessageRepliesOnceAndSkipsTextHandler() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        TextMessageRouter textMessageRouter = mock(TextMessageRouter.class);
        AudioMessageHandler audioMessageHandler = mock(AudioMessageHandler.class);
        ImageMessageService imageMessageService = mock(ImageMessageService.class);
        VisionService visionService = mock(VisionService.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        when(persistenceService.saveInboundIfAbsent(anyString(), org.mockito.ArgumentMatchers.any(), anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.nullable(String.class)))
                .thenReturn(Optional.of(mock(ChatMessageRecord.class)));
        ImageMessageHandler imageMessageHandler = new ImageMessageHandler(imageMessageService, visionService);
        ReflectionTestUtils.setField(imageMessageHandler, "imagePrompt", "分析图片");
        MessageItem firstImage = imageItem();
        MessageItem secondImage = imageItem();
        ImagePayload payload = new ImagePayload(new byte[]{1, 2, 3}, "png", "image/png", 20, 20, 3);
        when(imageMessageService.downloadAndInspect("user-1", firstImage))
                .thenReturn(new ImageDownloadResult(true, "png", 20, 20, 3, "图片下载成功", payload));
        when(visionService.analyzeImage(eq(payload), eq("分析图片"))).thenReturn(VisionAnalysisResult.success("这是一张测试图片。"));
        WechatBotService service = new WechatBotService(client, imageMessageHandler, audioMessageHandler, textMessageRouter, persistenceService);

        WeixinMessage message = new WeixinMessage();
        message.setFrom_user_id("user-1");
        message.setItem_list(List.of(firstImage, secondImage));

        service.handleMessages(List.of(message));

        verify(imageMessageService, times(1)).downloadAndInspect("user-1", firstImage);
        verify(imageMessageService, never()).downloadAndInspect("user-1", secondImage);
        verify(visionService, times(1)).analyzeImage(payload, "分析图片");
        verify(client, times(1)).sendText("user-1", "这是一张测试图片。");
        verify(audioMessageHandler, never()).handle(anyString(), org.mockito.ArgumentMatchers.any());
        verify(textMessageRouter, never()).route(anyString(), anyString());
    }

    @Test
    void textMessageUsesTextRouter() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        ImageMessageHandler imageMessageHandler = mock(ImageMessageHandler.class);
        AudioMessageHandler audioMessageHandler = mock(AudioMessageHandler.class);
        TextMessageRouter textMessageRouter = mock(TextMessageRouter.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        when(persistenceService.saveInboundIfAbsent(anyString(), org.mockito.ArgumentMatchers.any(), anyString(), org.mockito.ArgumentMatchers.any(), anyString()))
                .thenReturn(Optional.of(mock(ChatMessageRecord.class)));
        when(textMessageRouter.route("user-1", "你好", null, null)).thenReturn(TextRouteResult.handled("你好呀"));
        WechatBotService service = new WechatBotService(client, imageMessageHandler, audioMessageHandler, textMessageRouter, persistenceService);

        WeixinMessage message = new WeixinMessage();
        message.setFrom_user_id("user-1");
        message.setItem_list(List.of(textItem("你好")));

        service.handleMessages(List.of(message));

        verify(imageMessageHandler, never()).handle(org.mockito.ArgumentMatchers.any(com.example.ilinkbot.bot.message.InboundMessageContext.class), org.mockito.ArgumentMatchers.any());
        verify(audioMessageHandler, never()).handle(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(textMessageRouter).route("user-1", "你好", null, null);
        verify(client).sendText("user-1", "你好呀");
    }

    @Test
    void imageGenerationReplyComesFromTextRouter() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        ImageMessageHandler imageMessageHandler = mock(ImageMessageHandler.class);
        AudioMessageHandler audioMessageHandler = mock(AudioMessageHandler.class);
        TextMessageRouter textMessageRouter = mock(TextMessageRouter.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        when(persistenceService.saveInboundIfAbsent(anyString(), org.mockito.ArgumentMatchers.any(), anyString(), org.mockito.ArgumentMatchers.any(), anyString()))
                .thenReturn(Optional.of(mock(ChatMessageRecord.class)));
        when(textMessageRouter.route("user-1", "生图：一只猫", null, null))
                .thenReturn(TextRouteResult.handled("收到啦，正在为你生成图片，请稍等一会儿。"));
        WechatBotService service = new WechatBotService(client, imageMessageHandler, audioMessageHandler, textMessageRouter, persistenceService);

        WeixinMessage message = new WeixinMessage();
        message.setFrom_user_id("user-1");
        message.setItem_list(List.of(textItem("生图：一只猫")));

        service.handleMessages(List.of(message));

        verify(imageMessageHandler, never()).handle(org.mockito.ArgumentMatchers.any(com.example.ilinkbot.bot.message.InboundMessageContext.class), org.mockito.ArgumentMatchers.any());
        verify(audioMessageHandler, never()).handle(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(textMessageRouter).route("user-1", "生图：一只猫", null, null);
        verify(client).sendText("user-1", "收到啦，正在为你生成图片，请稍等一会儿。");
    }

    @Test
    void imageWithTextPassesTextAsExplicitImageInstruction() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        ImageMessageHandler imageMessageHandler = mock(ImageMessageHandler.class);
        AudioMessageHandler audioMessageHandler = mock(AudioMessageHandler.class);
        TextMessageRouter textMessageRouter = mock(TextMessageRouter.class);
        ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
        when(persistenceService.saveInboundIfAbsent(anyString(), org.mockito.ArgumentMatchers.any(), anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.nullable(String.class)))
                .thenReturn(Optional.of(mock(ChatMessageRecord.class)));
        MessageItem image = imageItem();
        when(imageMessageHandler.handle(
                org.mockito.ArgumentMatchers.any(com.example.ilinkbot.bot.message.InboundMessageContext.class),
                eq(image),
                eq("这个报错怎么修")
        )).thenReturn("请检查数据库连接配置。");
        WechatBotService service = new WechatBotService(client, imageMessageHandler, audioMessageHandler, textMessageRouter, persistenceService);
        WeixinMessage message = new WeixinMessage();
        message.setFrom_user_id("user-1");
        message.setItem_list(List.of(image, textItem("这个报错怎么修")));

        service.handleMessages(List.of(message));

        verify(imageMessageHandler).handle(
                org.mockito.ArgumentMatchers.any(com.example.ilinkbot.bot.message.InboundMessageContext.class),
                eq(image),
                eq("这个报错怎么修")
        );
        verify(client).sendText("user-1", "请检查数据库连接配置。");
        verify(textMessageRouter, never()).route(anyString(), anyString());
    }

    private MessageItem imageItem() {
        MessageItem item = new MessageItem();
        item.setImage_item(new ImageItem());
        return item;
    }

    private MessageItem textItem(String text) {
        MessageItem item = new MessageItem();
        item.setText_item(new TextItem(text));
        return item;
    }
}
