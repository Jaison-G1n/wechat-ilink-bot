package com.example.ilinkbot.router;

import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.VoiceReplyCommandHandler;
import com.example.ilinkbot.handler.ImageGenerationCommandHandler;
import com.example.ilinkbot.handler.MessageHandler;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.intent.ImageGenerationIntent;
import com.example.ilinkbot.intent.SemanticTextIntent;
import com.example.ilinkbot.intent.SemanticTextIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntentType;
import com.example.ilinkbot.intent.VoiceReplyIntent;
import com.example.ilinkbot.intent.VoiceReplyIntentDetector;
import com.example.ilinkbot.voiceswitch.VoiceSwitchHandler;
import com.example.ilinkbot.voiceswitch.VoiceSwitchResult;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.intent.VoiceReplyRequestType;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.model.image.generation.ImageGenerationResult;
import com.example.ilinkbot.service.recipe.RecipeChatService;
import com.example.ilinkbot.service.voice.NativeVoiceEchoTestService;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class TextMessageRouter {

    private static final String AUDIO_PENDING_REPLY = "好呀，下一段语音发来后我会帮你认真听一听。";

    private final ImageGenerationCommandHandler imageGenerationCommandHandler;

    private final MessageHandler messageHandler;

    private final AudioIntentDetector audioIntentDetector;

    private final VoiceReplyIntentDetector voiceReplyIntentDetector;

    private final VoiceReplyCommandHandler voiceReplyCommandHandler;

    private final LastReplyVoiceHandler lastReplyVoiceHandler;

    private final NativeVoiceEchoTestService nativeVoiceEchoTestService;

    private final VoiceSwitchHandler voiceSwitchHandler;

    private final BotUserPersistenceService botUserPersistenceService;


    private final SemanticTextIntentDetector semanticTextIntentDetector;

    private final RecipeChatService recipeChatService;

    public TextRouteResult route(String userId, String text) {
        return route(userId, text, null, null);
    }

    public TextRouteResult route(String userId, String text, String contextToken, String inboundMessageId) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(text)) {
            return TextRouteResult.ignored();
        }

        if (nativeVoiceEchoTestService.isStartCommand(text)) {
            return TextRouteResult.handled(nativeVoiceEchoTestService.start(userId));
        }
        var confirmation = nativeVoiceEchoTestService.recordConfirmation(userId, text);
        if (confirmation != null && confirmation.isPresent()) {
            return TextRouteResult.handled(confirmation.get());
        }

        log.info("Checking voice switch text={}", text);
        VoiceSwitchResult voiceSwitchResult = voiceSwitchHandler.handle(text);
        if (voiceSwitchResult.switched()) {
            botUserPersistenceService.updatePreferredVoice(userId, voiceSwitchResult.voiceId());
            return TextRouteResult.handled(voiceSwitchResult.confirmationText());
        }

        VoiceReplyIntent voiceReplyIntent = voiceReplyIntentDetector.detect(text);
        if (voiceReplyIntent.voiceRequested()) {
            VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                    userId,
                    contextToken,
                    voiceReplyIntent.type() == VoiceReplyRequestType.ANSWER_CURRENT || voiceReplyIntent.type() == VoiceReplyRequestType.READ_TEXT
                            ? voiceReplyIntent.cleanedText()
                            : text,
                    Instant.now(),
                    inboundMessageId
            );
            String reply = switch (voiceReplyIntent.type()) {
                case READ_LAST_REPLY -> lastReplyVoiceHandler.handle(requestContext);
                case READ_TEXT -> voiceReplyCommandHandler.readText(requestContext);
                case ANSWER_CURRENT -> voiceReplyCommandHandler.handle(requestContext);
                case NONE -> "";
            };
            return TextRouteResult.handled(reply);
        }

        if (audioIntentDetector.registerPendingIfNeeded(userId, text)) {
            log.info("收到待处理语音任务文字指令，userId={}，textLength={}", userId, text.length());
            return TextRouteResult.handled(AUDIO_PENDING_REPLY);
        }

        if (imageGenerationCommandHandler.supports(userId, text)) {
            ImageGenerationResult result = imageGenerationCommandHandler.handle(userId, text);
            return TextRouteResult.handled(result.reply());
        }

        TextRouteResult semanticResult = routeBySemanticIntent(userId, text, contextToken, inboundMessageId);
        if (semanticResult.handled()) {
            return semanticResult;
        }

        String reply = messageHandler.handle(text);
        return TextRouteResult.handled(reply);
    }

    private TextRouteResult routeBySemanticIntent(String userId, String text, String contextToken, String inboundMessageId) {
        SemanticTextIntent intent = semanticTextIntentDetector.detect(text);
        if (intent == null || intent.type() == SemanticTextIntentType.CHAT || intent.type() == SemanticTextIntentType.UNKNOWN) {
            return TextRouteResult.ignored();
        }

        return switch (intent.type()) {

            case READ_TEXT -> routeSemanticReadText(
                    userId,
                    text,
                    intent,
                    contextToken,
                    inboundMessageId
            );

            case VOICE_REPLY -> routeSemanticVoiceReply(
                    userId,
                    text,
                    intent,
                    contextToken,
                    inboundMessageId
            );

            case READ_LAST_REPLY -> routeSemanticReadLastReply(
                    userId,
                    text,
                    contextToken,
                    inboundMessageId
            );

            case IMAGE_GENERATION -> routeSemanticImageGeneration(
                    userId,
                    text,
                    intent
            );

            case AUDIO_ANALYSIS_PENDING -> routeSemanticAudioPending(
                    userId,
                    text,
                    intent
            );

            case RECIPE -> routeRecipe(text);

            case CHAT, UNKNOWN -> TextRouteResult.ignored();
        };
    }

    private TextRouteResult routeSemanticReadText(String userId, String text, SemanticTextIntent intent, String contextToken, String inboundMessageId) {
        VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                userId,
                contextToken,
                intent.effectiveText(text),
                Instant.now(),
                inboundMessageId
        );
        return TextRouteResult.handled(voiceReplyCommandHandler.readText(requestContext));
    }

    private TextRouteResult routeSemanticVoiceReply(String userId, String text, SemanticTextIntent intent, String contextToken, String inboundMessageId) {
        VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                userId,
                contextToken,
                intent.effectiveText(text),
                Instant.now(),
                inboundMessageId
        );
        return TextRouteResult.handled(voiceReplyCommandHandler.handle(requestContext));
    }

    private TextRouteResult routeSemanticReadLastReply(String userId, String text, String contextToken, String inboundMessageId) {
        VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                userId,
                contextToken,
                text,
                Instant.now(),
                inboundMessageId
        );
        return TextRouteResult.handled(lastReplyVoiceHandler.handle(requestContext));
    }

    private TextRouteResult routeSemanticImageGeneration(String userId, String text, SemanticTextIntent intent) {
        ImageGenerationResult result = imageGenerationCommandHandler.handle(
                userId,
                new ImageGenerationIntent(intent.effectiveText(text), false)
        );
        return TextRouteResult.handled(result.reply());
    }

    private TextRouteResult routeSemanticAudioPending(String userId, String text, SemanticTextIntent intent) {
        if (!audioIntentDetector.registerPending(userId, intent.effectiveText(text))) {
            return TextRouteResult.ignored();
        }
        log.info("语义意图识别为待处理语音任务，userId={}，textLength={}", userId, text.length());
        return TextRouteResult.handled(AUDIO_PENDING_REPLY);
    }

    private TextRouteResult routeRecipe(String text) {

        String reply =
                recipeChatService.handle(text);

        return TextRouteResult.handled(reply);
    }
}
