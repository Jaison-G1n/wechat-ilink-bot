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
import com.example.ilinkbot.service.chat.AgentChatService;
import org.junit.jupiter.api.Test;

class TextMessageRouterTests {
    @Test
    void normalTextUsesAgentChat() {
        AgentChatService chatService = mock(AgentChatService.class);
        when(chatService.chat("user-1", "\u4f60\u597d", null)).thenReturn("\u4f60\u597d\u5440");
        assertThat(router(mock(ImageGenerationCommandHandler.class), chatService, mock(AudioIntentDetector.class))
                .route("user-1", "\u4f60\u597d").reply()).isEqualTo("\u4f60\u597d\u5440");
    }

    @Test
    void imageCommandSkipsAgentChat() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        AgentChatService chatService = mock(AgentChatService.class);
        when(imageHandler.supports("user-1", "\u751f\u56fe\uff1a\u732b")).thenReturn(true);
        when(imageHandler.handle("user-1", "\u751f\u56fe\uff1a\u732b")).thenReturn(new ImageGenerationResult(true, "\u6b63\u5728\u751f\u6210"));
        assertThat(router(imageHandler, chatService, mock(AudioIntentDetector.class)).route("user-1", "\u751f\u56fe\uff1a\u732b").reply())
                .isEqualTo("\u6b63\u5728\u751f\u6210");
        verify(chatService, never()).chat("user-1", "\u751f\u56fe\uff1a\u732b", null);
    }

    @Test
    void semanticImageIntentUsesEffectivePrompt() {
        ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
        SemanticTextIntentDetector semanticDetector = mock(SemanticTextIntentDetector.class);
        when(semanticDetector.detect("\u6211\u60f3\u770b\u5c0f\u72d7")).thenReturn(new SemanticTextIntent(SemanticTextIntentType.IMAGE_GENERATION, "\u5c0f\u72d7\u51b2\u6d6a"));
        when(imageHandler.handle(org.mockito.ArgumentMatchers.eq("user-1"), org.mockito.ArgumentMatchers.<ImageGenerationIntent>any()))
                .thenReturn(new ImageGenerationResult(true, "\u6b63\u5728\u751f\u6210"));
        TextMessageRouter router = new TextMessageRouter(imageHandler, mock(AgentChatService.class), mock(AudioIntentDetector.class),
                new VoiceReplyIntentDetector(), mock(VoiceReplyCommandHandler.class), mock(LastReplyVoiceHandler.class), semanticDetector);
        assertThat(router.route("user-1", "\u6211\u60f3\u770b\u5c0f\u72d7").reply()).isEqualTo("\u6b63\u5728\u751f\u6210");
        verify(imageHandler).handle(org.mockito.ArgumentMatchers.eq("user-1"),
                org.mockito.ArgumentMatchers.<ImageGenerationIntent>argThat(intent -> "\u5c0f\u72d7\u51b2\u6d6a".equals(intent.prompt())));
    }

    private TextMessageRouter router(ImageGenerationCommandHandler imageHandler, AgentChatService chatService, AudioIntentDetector audioIntentDetector) {
        SemanticTextIntentDetector semanticDetector = mock(SemanticTextIntentDetector.class);
        when(semanticDetector.detect(org.mockito.ArgumentMatchers.anyString())).thenReturn(SemanticTextIntent.chat());
        return new TextMessageRouter(imageHandler, chatService, audioIntentDetector, new VoiceReplyIntentDetector(),
                mock(VoiceReplyCommandHandler.class), mock(LastReplyVoiceHandler.class), semanticDetector);
    }
}
