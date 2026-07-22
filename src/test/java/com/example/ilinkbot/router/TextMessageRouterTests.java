package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.handler.ImageGenerationCommandHandler;
import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.VoiceReplyCommandHandler;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.intent.ImageGenerationIntent;
import com.example.ilinkbot.intent.SemanticTextIntent;
import com.example.ilinkbot.intent.SemanticTextIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntentType;
import com.example.ilinkbot.intent.VoiceReplyIntentDetector;
import com.example.ilinkbot.model.image.generation.ImageGenerationResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.service.chat.ToolCallingChatService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.voice.NativeVoiceEchoTestService;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class TextMessageRouterTests {

    @Test
    void imageGenerationCommandSkipsChatHandler() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, chatService, audioIntentDetector);
        when(imageHandler.supports("user-1", "生图：一只猫")).thenReturn(true);
        when(imageHandler.handle("user-1", "生图：一只猫"))
                .thenReturn(new ImageGenerationResult(true, "正在生成"));

        TextRouteResult result = router.route("user-1", "生图：一只猫");

        assertThat(result.handled()).isTrue();
        assertThat(result.reply()).isEqualTo("正在生成");
        verify(chatService, never()).chat(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.nullable(String.class)
        );
    }

    @Test
    void normalTextUsesChatHandler() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, chatService, audioIntentDetector);
        when(imageHandler.supports("user-1", "你好")).thenReturn(false);
        when(chatService.chat("user-1", "你好", null)).thenReturn("你好呀");

        TextRouteResult result = router.route("user-1", "你好");

        assertThat(result.reply()).isEqualTo("你好呀");
        verify(chatService).chat("user-1", "你好", null);
    }

    @Test
    void confirmedFollowUpRunsBeforeSemanticIntentAndNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUpService = new FollowUpConversationService(Duration.ofMinutes(10));
        followUpService.register(
                "user-1",
                "IMAGE_DISCOVERY",
                "payload",
                "这是一张报错截图。",
                List.of(new FollowUpConversationService.Option<>(
                        "DIAGNOSE_ERROR",
                        "继续分析报错",
                        (userId, payload) -> "这是报错分析结果"
                ))
        );
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector,
                followUpService
        );

        TextRouteResult result = router.route("user-1", "是");

        assertThat(result.reply()).isEqualTo("这是报错分析结果");
        verify(semanticTextIntentDetector, never()).detect(org.mockito.ArgumentMatchers.anyString());
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void contextualVideoWantReplyNeverFallsThroughToNormalChat() {
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUpService = new FollowUpConversationService(Duration.ofMinutes(10));
        followUpService.register(
                "user-1",
                FollowUpConversationService.SUBTITLE_VIDEO_CONFIRMATION,
                "video-request",
                "语音文件已经发送。",
                List.of(new FollowUpConversationService.Option<>(
                        "GENERATE_SUBTITLE_VIDEO",
                        "生成带字幕的视频",
                        java.util.Set.of("要", "做吧"),
                        (userId, payload) -> "正在生成字幕视频，请稍候。"
                ))
        );
        TextMessageRouter router = new TextMessageRouter(
                mock(ImageGenerationCommandHandler.class),
                chatService,
                mock(AudioIntentDetector.class),
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector,
                followUpService
        );

        TextRouteResult result = router.route("user-1", "要", "ctx-2", "msg-2");

        assertThat(result.reply()).isEqualTo("正在生成字幕视频，请稍候。");
        verify(semanticTextIntentDetector, never()).detect(org.mockito.ArgumentMatchers.anyString());
        verify(chatService, never()).chat(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.nullable(String.class)
        );
    }

    @Test
    void pendingAudioTextCommandSkipsChatHandler() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, chatService, audioIntentDetector);
        when(audioIntentDetector.registerPendingIfNeeded("user-1", "评价我下一段唱歌")).thenReturn(true);

        TextRouteResult result = router.route("user-1", "评价我下一段唱歌");

        assertThat(result.reply()).contains("下一段语音");
        verify(imageHandler, never()).supports(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void voiceReplyCommandSkipsNormalChatAndImageGeneration() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastReplyVoiceHandler = mock(LastReplyVoiceHandler.class);
        NativeVoiceEchoTestService echoTestService = mock(NativeVoiceEchoTestService.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                voiceHandler,
                lastReplyVoiceHandler,
                echoTestService,
                semanticTextIntentDetector
        );
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");

        TextRouteResult result = router.route("user-1", "用语音回答：介绍Java", "ctx-1", "msg-1");

        assertThat(result.handled()).isTrue();
        assertThat(result.reply()).isEmpty();
        verify(voiceHandler).handle(org.mockito.ArgumentMatchers.argThat(context ->
                "user-1".equals(context.userId())
                        && "ctx-1".equals(context.contextToken())
                        && "介绍Java".equals(context.requestText())
        ));
        verify(semanticTextIntentDetector, never()).detect(org.mockito.ArgumentMatchers.anyString());
        verify(imageHandler, never()).supports(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void compoundVoiceVideoCommandPassesCleanQuestionAndVideoRequestToHandler() {
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        TextMessageRouter router = new TextMessageRouter(
                mock(ImageGenerationCommandHandler.class),
                mock(ToolCallingChatService.class),
                mock(AudioIntentDetector.class),
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                mock(SemanticTextIntentDetector.class)
        );
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class)))
                .thenReturn("正在生成语音中，请稍等一下。");

        TextRouteResult result = router.route(
                "user-1", "语音回复我 今天杭州天气怎么样 并生成视频字幕", "ctx-1", "msg-1"
        );

        assertThat(result.reply()).isEqualTo("正在生成语音中，请稍等一下。");
        verify(voiceHandler).handle(org.mockito.ArgumentMatchers.argThat(context ->
                "今天杭州天气怎么样".equals(context.requestText())
                        && context.subtitleVideoRequested()
        ));
    }

    @Test
    void bareVoiceReplyCommandMakesTheNextMessageItsQuestion() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                mock(AudioIntentDetector.class),
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                mock(SemanticTextIntentDetector.class)
        );
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.argThat(context ->
                context != null && context.requestText().isEmpty()
        ))).thenReturn("请告诉我需要用语音回答的问题。");
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.argThat(context ->
                context != null && "南邮计科怎么样".equals(context.requestText())
        ))).thenReturn("正在生成语音中，请稍等一下。");
        when(chatService.chat("user-1", "南邮计科怎么样", "msg-2")).thenReturn("普通文字回答");

        TextRouteResult prompt = router.route("user-1", "语音回复我", "ctx-1", "msg-1");
        TextRouteResult answer = router.route("user-1", "南邮计科怎么样", "ctx-2", "msg-2");

        assertThat(prompt.reply()).isEqualTo("请告诉我需要用语音回答的问题。");
        assertThat(answer.reply()).isEqualTo("正在生成语音中，请稍等一下。");
        verify(voiceHandler).handle(org.mockito.ArgumentMatchers.argThat(context ->
                "ctx-2".equals(context.contextToken())
                        && "msg-2".equals(context.inboundMessageId())
                        && "南邮计科怎么样".equals(context.requestText())
        ));
        verify(chatService, never()).chat("user-1", "南邮计科怎么样", "msg-2");
    }

    @Test
    void bareVoiceReplyCommandCanBeCancelledBeforeTheQuestion() {
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        TextMessageRouter router = new TextMessageRouter(
                mock(ImageGenerationCommandHandler.class),
                mock(ToolCallingChatService.class),
                mock(AudioIntentDetector.class),
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                mock(SemanticTextIntentDetector.class)
        );
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class)))
                .thenReturn("请告诉我需要用语音回答的问题。");

        router.route("user-1", "语音回复我", "ctx-1", "msg-1");
        TextRouteResult result = router.route("user-1", "取消", "ctx-2", "msg-2");

        assertThat(result.reply()).isEqualTo("已取消这次语音回答。");
        verify(voiceHandler, org.mockito.Mockito.times(1))
                .handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class));
    }

    @Test
    void unavailableVoiceFeatureDoesNotCaptureTheNextNormalMessage() {
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        TextMessageRouter router = new TextMessageRouter(
                mock(ImageGenerationCommandHandler.class),
                chatService,
                mock(AudioIntentDetector.class),
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                mock(SemanticTextIntentDetector.class)
        );
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class)))
                .thenReturn("语音回复功能当前未启用。");
        when(chatService.chat("user-1", "南邮计科怎么样", "msg-2")).thenReturn("普通文字回答");

        router.route("user-1", "语音回复我", "ctx-1", "msg-1");
        TextRouteResult result = router.route("user-1", "南邮计科怎么样", "ctx-2", "msg-2");

        assertThat(result.reply()).isEqualTo("普通文字回答");
        verify(chatService).chat("user-1", "南邮计科怎么样", "msg-2");
    }

    @Test
    void readTextVoiceCommandSkipsSemanticIntentAndNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector
        );
        when(voiceHandler.readText(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");

        TextRouteResult result = router.route("user-1", "请朗读南京邮电大学，并用语音回复给我", "ctx-1", "msg-1");

        assertThat(result.handled()).isTrue();
        verify(voiceHandler).readText(org.mockito.ArgumentMatchers.argThat(context ->
                "user-1".equals(context.userId())
                        && "ctx-1".equals(context.contextToken())
                        && "南京邮电大学".equals(context.requestText())
        ));
        verify(voiceHandler, never()).handle(org.mockito.ArgumentMatchers.any());
        verify(semanticTextIntentDetector, never()).detect(org.mockito.ArgumentMatchers.anyString());
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void giveMeReadAloudCommandSkipsSemanticIntentAndNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector
        );
        when(voiceHandler.readText(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");

        TextRouteResult result = router.route("user-1", "给我朗读一下南京邮电大学", "ctx-1", "msg-1");

        assertThat(result.handled()).isTrue();
        verify(voiceHandler).readText(org.mockito.ArgumentMatchers.argThat(context ->
                "南京邮电大学".equals(context.requestText())
        ));
        verify(voiceHandler, never()).handle(org.mockito.ArgumentMatchers.any());
        verify(semanticTextIntentDetector, never()).detect(org.mockito.ArgumentMatchers.anyString());
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void voiceConceptQuestionUsesNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, chatService, audioIntentDetector);
        when(chatService.chat("user-1", "语音识别是什么", null)).thenReturn("这是一个概念");

        TextRouteResult result = router.route("user-1", "语音识别是什么");

        assertThat(result.reply()).isEqualTo("这是一个概念");
        verify(chatService).chat("user-1", "语音识别是什么", null);
    }

    @Test
    void semanticVoiceReplySkipsNormalChatWhenRulesMiss() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        when(semanticTextIntentDetector.detect("把南京邮电大学用声音说给我听"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.VOICE_REPLY, "南京邮电大学"));
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector
        );

        TextRouteResult result = router.route("user-1", "把南京邮电大学用声音说给我听", "ctx-1", "msg-1");

        assertThat(result.handled()).isTrue();
        verify(voiceHandler).handle(org.mockito.ArgumentMatchers.argThat(context ->
                "南京邮电大学".equals(context.requestText())
        ));
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void semanticReadTextSkipsVoiceAnswerGenerationWhenRulesMiss() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        when(semanticTextIntentDetector.detect("把南京邮电大学念出来"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.READ_TEXT, "南京邮电大学"));
        when(voiceHandler.readText(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                voiceHandler,
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector
        );

        TextRouteResult result = router.route("user-1", "把南京邮电大学念出来", "ctx-1", "msg-1");

        assertThat(result.handled()).isTrue();
        verify(voiceHandler).readText(org.mockito.ArgumentMatchers.argThat(context ->
                "南京邮电大学".equals(context.requestText())
        ));
        verify(voiceHandler, never()).handle(org.mockito.ArgumentMatchers.any());
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void semanticImageGenerationSkipsNormalChatWhenRulesMiss() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        when(semanticTextIntentDetector.detect("我想看一张小狗在海边冲浪的图"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.IMAGE_GENERATION, "小狗在海边冲浪"));
        when(imageHandler.handle(org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.<ImageGenerationIntent>argThat(intent ->
                "小狗在海边冲浪".equals(intent.prompt())
        ))).thenReturn(new ImageGenerationResult(true, "正在生成"));
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector
        );

        TextRouteResult result = router.route("user-1", "我想看一张小狗在海边冲浪的图");

        assertThat(result.reply()).isEqualTo("正在生成");
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    @Test
    void nativeVoiceEchoCommandStartsTest() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        ToolCallingChatService chatService = mock(ToolCallingChatService.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        NativeVoiceEchoTestService echoTestService = mock(NativeVoiceEchoTestService.class);
        when(echoTestService.isStartCommand("测试语音气泡")).thenReturn(true);
        when(echoTestService.start("user-1")).thenReturn("请发送语音");
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                echoTestService,
                mock(SemanticTextIntentDetector.class)
        );

        TextRouteResult result = router.route("user-1", "测试语音气泡");

        assertThat(result.reply()).isEqualTo("请发送语音");
        verify(chatService, never()).chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(String.class));
    }

    private TextMessageRouter router(
            ImageGenerationCommandHandler imageHandler,
            ToolCallingChatService chatService,
            AudioIntentDetector audioIntentDetector
    ) {
        return new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticChatDetector()
        );
    }

    private SemanticTextIntentDetector semanticChatDetector() {
        SemanticTextIntentDetector detector = mock(SemanticTextIntentDetector.class);
        when(detector.detect(org.mockito.ArgumentMatchers.anyString())).thenReturn(SemanticTextIntent.chat());
        return detector;
    }
}
