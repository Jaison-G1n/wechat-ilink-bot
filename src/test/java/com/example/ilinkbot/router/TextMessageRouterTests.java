package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.FileGenerationCommandHandler;
import com.example.ilinkbot.handler.ImageGenerationCommandHandler;
import com.example.ilinkbot.handler.MessageHandler;
import com.example.ilinkbot.handler.VoiceReplyCommandHandler;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.intent.ImageGenerationIntent;
import com.example.ilinkbot.intent.SemanticTextIntent;
import com.example.ilinkbot.intent.SemanticTextIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntentType;
import com.example.ilinkbot.intent.VoiceReplyIntentDetector;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.model.image.generation.ImageGenerationResult;
import com.example.ilinkbot.model.file.FileGenerationResult;
import com.example.ilinkbot.service.voice.NativeVoiceEchoTestService;
import org.junit.jupiter.api.Test;

class TextMessageRouterTests {

    @Test
    void imageGenerationCommandSkipsChatHandler() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, messageHandler, audioIntentDetector);
        when(imageHandler.supports("user-1", "生图：一只猫")).thenReturn(true);
        when(imageHandler.handle("user-1", "生图：一只猫"))
                .thenReturn(new ImageGenerationResult(true, "正在生成"));

        TextRouteResult result = router.route("user-1", "生图：一只猫");

        assertThat(result.handled()).isTrue();
        assertThat(result.reply()).isEqualTo("正在生成");
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void normalTextUsesChatHandler() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, messageHandler, audioIntentDetector);
        when(imageHandler.supports("user-1", "你好")).thenReturn(false);
        when(messageHandler.handle("你好")).thenReturn("你好呀");

        TextRouteResult result = router.route("user-1", "你好");

        assertThat(result.reply()).isEqualTo("你好呀");
        verify(messageHandler).handle("你好");
    }

    @Test
    void pendingAudioTextCommandSkipsChatHandler() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, messageHandler, audioIntentDetector);
        when(audioIntentDetector.registerPendingIfNeeded("user-1", "评价我下一段唱歌")).thenReturn(true);

        TextRouteResult result = router.route("user-1", "评价我下一段唱歌");

        assertThat(result.reply()).contains("下一段语音");
        verify(imageHandler, never()).supports(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void voiceReplyCommandSkipsNormalChatAndImageGeneration() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastReplyVoiceHandler = mock(LastReplyVoiceHandler.class);
        NativeVoiceEchoTestService echoTestService = mock(NativeVoiceEchoTestService.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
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
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void readTextVoiceCommandSkipsSemanticIntentAndNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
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
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void giveMeReadAloudCommandSkipsSemanticIntentAndNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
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
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void voiceConceptQuestionUsesNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        TextMessageRouter router = router(imageHandler, messageHandler, audioIntentDetector);
        when(messageHandler.handle("语音识别是什么")).thenReturn("这是一个概念");

        TextRouteResult result = router.route("user-1", "语音识别是什么");

        assertThat(result.reply()).isEqualTo("这是一个概念");
        verify(messageHandler).handle("语音识别是什么");
    }

    @Test
    void semanticVoiceReplySkipsNormalChatWhenRulesMiss() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        when(semanticTextIntentDetector.detect("把南京邮电大学用声音说给我听"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.VOICE_REPLY, "南京邮电大学"));
        when(voiceHandler.handle(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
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
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void semanticReadTextSkipsVoiceAnswerGenerationWhenRulesMiss() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        VoiceReplyCommandHandler voiceHandler = mock(VoiceReplyCommandHandler.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        when(semanticTextIntentDetector.detect("把南京邮电大学念出来"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.READ_TEXT, "南京邮电大学"));
        when(voiceHandler.readText(org.mockito.ArgumentMatchers.any(VoiceReplyRequestContext.class))).thenReturn("");
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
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
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void semanticImageGenerationSkipsNormalChatWhenRulesMiss() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        SemanticTextIntentDetector semanticTextIntentDetector = mock(SemanticTextIntentDetector.class);
        when(semanticTextIntentDetector.detect("我想看一张小狗在海边冲浪的图"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.IMAGE_GENERATION, "小狗在海边冲浪"));
        when(imageHandler.handle(org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.<ImageGenerationIntent>argThat(intent ->
                "小狗在海边冲浪".equals(intent.prompt())
        ))).thenReturn(new ImageGenerationResult(true, "正在生成"));
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class),
                semanticTextIntentDetector
        );

        TextRouteResult result = router.route("user-1", "我想看一张小狗在海边冲浪的图");

        assertThat(result.reply()).isEqualTo("正在生成");
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void semanticFileGenerationSubmitsFileTaskAndSkipsNormalChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        SemanticTextIntentDetector detector = mock(SemanticTextIntentDetector.class);
        FileGenerationCommandHandler fileHandler = mock(FileGenerationCommandHandler.class);
        when(detector.detect("帮我制作一份项目周报文档"))
                .thenReturn(new SemanticTextIntent(SemanticTextIntentType.FILE_GENERATION, "生成项目周报Word文件"));
        when(fileHandler.handle("user-1", "生成项目周报Word文件"))
                .thenReturn(new FileGenerationResult(true, "正在准备文件中，请稍等一下。"));
        TextMessageRouter router = new TextMessageRouter(
                imageHandler, messageHandler, mock(AudioIntentDetector.class), new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class), mock(LastReplyVoiceHandler.class),
                mock(NativeVoiceEchoTestService.class), detector, fileHandler);

        TextRouteResult result = router.route("user-1", "帮我制作一份项目周报文档");

        assertThat(result.reply()).contains("准备文件");
        verify(fileHandler).handle("user-1", "生成项目周报Word文件");
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void nativeVoiceEchoCommandStartsTest() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        MessageHandler messageHandler = mock(MessageHandler.class);
        AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
        NativeVoiceEchoTestService echoTestService = mock(NativeVoiceEchoTestService.class);
        when(echoTestService.isStartCommand("测试语音气泡")).thenReturn(true);
        when(echoTestService.start("user-1")).thenReturn("请发送语音");
        TextMessageRouter router = new TextMessageRouter(
                imageHandler,
                messageHandler,
                audioIntentDetector,
                new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class),
                mock(LastReplyVoiceHandler.class),
                echoTestService,
                mock(SemanticTextIntentDetector.class)
        );

        TextRouteResult result = router.route("user-1", "测试语音气泡");

        assertThat(result.reply()).isEqualTo("请发送语音");
        verify(messageHandler, never()).handle(org.mockito.ArgumentMatchers.anyString());
    }

    private TextMessageRouter router(
            ImageGenerationCommandHandler imageHandler,
            MessageHandler messageHandler,
            AudioIntentDetector audioIntentDetector
    ) {
        return new TextMessageRouter(
                imageHandler,
                messageHandler,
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
