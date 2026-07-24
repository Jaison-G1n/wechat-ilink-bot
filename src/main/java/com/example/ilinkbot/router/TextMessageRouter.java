package com.example.ilinkbot.router;

import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.FileGenerationCommandHandler;
import com.example.ilinkbot.service.voice.voiceswitch.VoiceSwitchHandler;
import com.example.ilinkbot.service.voice.voiceswitch.VoiceSwitchResult;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.handler.VoiceReplyCommandHandler;
import com.example.ilinkbot.handler.ImageGenerationCommandHandler;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.intent.ImageGenerationIntent;
import com.example.ilinkbot.intent.SemanticTextIntent;
import com.example.ilinkbot.intent.SemanticTextIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntentType;
import com.example.ilinkbot.intent.VoiceReplyIntent;
import com.example.ilinkbot.intent.VoiceReplyIntentDetector;
import com.example.ilinkbot.intent.VoiceReplyRequestType;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.model.image.generation.ImageGenerationResult;
import com.example.ilinkbot.service.chat.AgentChatService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.recipe.RecipeChatService;
import com.example.ilinkbot.service.voice.VoiceReplyService;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
public class TextMessageRouter {

    private static final String AUDIO_PENDING_REPLY = "好呀，下一段语音发来后我会帮你认真听一听。";
    private static final String VOICE_PENDING_CANCELLED_REPLY = "已取消这次语音回答。";
    private static final Duration VOICE_QUESTION_TTL = Duration.ofMinutes(2);
    private static final Set<String> VOICE_PENDING_CANCEL_WORDS = Set.of("取消", "算了", "不用了", "不需要");

    private final ImageGenerationCommandHandler imageGenerationCommandHandler;

    private final AgentChatService agentChatService;

    private final AudioIntentDetector audioIntentDetector;

    private final VoiceReplyIntentDetector voiceReplyIntentDetector;

    private final VoiceReplyCommandHandler voiceReplyCommandHandler;

    private final LastReplyVoiceHandler lastReplyVoiceHandler;

    private final SemanticTextIntentDetector semanticTextIntentDetector;

    private final FollowUpConversationService followUpConversationService;

    private final FileGenerationCommandHandler fileGenerationCommandHandler;

    private final VoiceSwitchHandler voiceSwitchHandler;

    private final BotUserPersistenceService botUserPersistenceService;

    private final RecipeChatService recipeChatService;

    private final ConcurrentMap<String, Instant> pendingVoiceQuestions = new ConcurrentHashMap<>();

    @Autowired
    public TextMessageRouter(
            ImageGenerationCommandHandler imageGenerationCommandHandler,
            AgentChatService agentChatService,
            AudioIntentDetector audioIntentDetector,
            VoiceReplyIntentDetector voiceReplyIntentDetector,
            VoiceReplyCommandHandler voiceReplyCommandHandler,
            LastReplyVoiceHandler lastReplyVoiceHandler,
            SemanticTextIntentDetector semanticTextIntentDetector,
            FollowUpConversationService followUpConversationService,
            FileGenerationCommandHandler fileGenerationCommandHandler,
            VoiceSwitchHandler voiceSwitchHandler,
            BotUserPersistenceService botUserPersistenceService,
            RecipeChatService recipeChatService
    ) {
        this.imageGenerationCommandHandler = imageGenerationCommandHandler;
        this.agentChatService = agentChatService;
        this.audioIntentDetector = audioIntentDetector;
        this.voiceReplyIntentDetector = voiceReplyIntentDetector;
        this.voiceReplyCommandHandler = voiceReplyCommandHandler;
        this.lastReplyVoiceHandler = lastReplyVoiceHandler;
        this.semanticTextIntentDetector = semanticTextIntentDetector;
        this.followUpConversationService = followUpConversationService;
        this.fileGenerationCommandHandler = fileGenerationCommandHandler;
        this.voiceSwitchHandler = voiceSwitchHandler;
        this.botUserPersistenceService = botUserPersistenceService;
        this.recipeChatService = recipeChatService;
    }

    public TextMessageRouter(
            ImageGenerationCommandHandler imageGenerationCommandHandler,
            AgentChatService agentChatService,
            AudioIntentDetector audioIntentDetector,
            VoiceReplyIntentDetector voiceReplyIntentDetector,
            VoiceReplyCommandHandler voiceReplyCommandHandler,
            LastReplyVoiceHandler lastReplyVoiceHandler,
            SemanticTextIntentDetector semanticTextIntentDetector
    ) {
        this(
                imageGenerationCommandHandler,
                agentChatService,
                audioIntentDetector,
                voiceReplyIntentDetector,
                voiceReplyCommandHandler,
                lastReplyVoiceHandler,
                semanticTextIntentDetector,
                null,
                null,
                null,
                null,
                null
        );
    }

    public TextRouteResult route(String userId, String text) {
        return route(userId, text, null, null);
    }

    public TextRouteResult route(String userId, String text, String contextToken, String inboundMessageId) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(text)) {
            return TextRouteResult.ignored();
        }

        VoiceSwitchResult voiceSwitchResult = voiceSwitchHandler.handle(text);
        if (voiceSwitchResult.switched()) {
            botUserPersistenceService.updatePreferredVoice(userId, voiceSwitchResult.voiceId());
            return TextRouteResult.handled(voiceSwitchResult.confirmationText());
        }

        if (followUpConversationService != null) {
            var followUpReply = followUpConversationService.handle(userId, text);
            if (followUpReply.isPresent()) {
                return TextRouteResult.handled(followUpReply.get());
            }
        }

        VoiceReplyIntent voiceReplyIntent = voiceReplyIntentDetector.detect(text);
        boolean pendingVoiceQuestion = consumePendingVoiceQuestion(userId);
        if (pendingVoiceQuestion && !voiceReplyIntent.voiceRequested()) {
            if (VOICE_PENDING_CANCEL_WORDS.contains(text.trim())) {
                return TextRouteResult.handled(VOICE_PENDING_CANCELLED_REPLY);
            }
            VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                    userId,
                    contextToken,
                    text.trim(),
                    Instant.now(),
                    inboundMessageId
            );
            return TextRouteResult.handled(voiceReplyCommandHandler.handle(requestContext));
        }

        if (voiceReplyIntent.voiceRequested()) {
            VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                    userId,
                    contextToken,
                    voiceReplyIntent.type() == VoiceReplyRequestType.ANSWER_CURRENT || voiceReplyIntent.type() == VoiceReplyRequestType.READ_TEXT
                            ? voiceReplyIntent.cleanedText()
                            : text,
                    Instant.now(),
                    inboundMessageId,
                    voiceReplyIntent.subtitleVideoRequested()
            );
            String reply = switch (voiceReplyIntent.type()) {
                case READ_LAST_REPLY -> lastReplyVoiceHandler.handle(requestContext);
                case READ_TEXT -> voiceReplyCommandHandler.readText(requestContext);
                case ANSWER_CURRENT -> voiceReplyCommandHandler.handle(requestContext);
                case NONE -> "";
            };
            if (voiceReplyIntent.type() == VoiceReplyRequestType.ANSWER_CURRENT
                    && !StringUtils.hasText(voiceReplyIntent.cleanedText())
                    && VoiceReplyService.EMPTY_QUESTION_REPLY.equals(reply)) {
                pendingVoiceQuestions.put(userId, Instant.now().plus(VOICE_QUESTION_TTL));
            }
            return TextRouteResult.handled(reply);
        }

        if (audioIntentDetector.registerPendingIfNeeded(userId, text)) {
            log.info("收到待处理语音任务文字指令，userId={}，textLength={}", userId, text.length());
            return TextRouteResult.handled(AUDIO_PENDING_REPLY);
        }

        if (fileGenerationCommandHandler != null && fileGenerationCommandHandler.supports(text)) {
            var result = fileGenerationCommandHandler.handle(userId, text);
            return TextRouteResult.handled(result.reply());
        }

        if (imageGenerationCommandHandler.supports(userId, text)) {
            ImageGenerationResult result = imageGenerationCommandHandler.handle(userId, text);
            return TextRouteResult.handled(result.reply());
        }

        TextRouteResult semanticResult = routeBySemanticIntent(userId, text, contextToken, inboundMessageId);
        if (semanticResult.handled()) {
            return semanticResult;
        }

        String reply = agentChatService.chat(userId, text, inboundMessageId);
        return TextRouteResult.handled(reply);
    }

    private boolean consumePendingVoiceQuestion(String userId) {
        AtomicBoolean consumed = new AtomicBoolean(false);
        Instant now = Instant.now();
        pendingVoiceQuestions.computeIfPresent(userId, (ignored, expiresAt) -> {
            if (expiresAt.isAfter(now)) consumed.set(true);
            return null;
        });
        return consumed.get();
    }

    private TextRouteResult routeBySemanticIntent(String userId, String text, String contextToken, String inboundMessageId) {
        SemanticTextIntent intent = semanticTextIntentDetector.detect(text);
        if (intent == null || intent.type() == SemanticTextIntentType.CHAT || intent.type() == SemanticTextIntentType.UNKNOWN) {
            return TextRouteResult.ignored();
        }

        return switch (intent.type()) {
            case READ_TEXT -> routeSemanticReadText(userId, text, intent, contextToken, inboundMessageId);
            case VOICE_REPLY -> routeSemanticVoiceReply(userId, text, intent, contextToken, inboundMessageId);
            case READ_LAST_REPLY -> routeSemanticReadLastReply(userId, text, contextToken, inboundMessageId);
            case IMAGE_GENERATION -> routeSemanticImageGeneration(userId, text, intent);
            case FILE_GENERATION -> routeSemanticFileGeneration(userId, text, intent);
            case RECIPE -> routeRecipe(text);
            case AUDIO_ANALYSIS_PENDING -> routeSemanticAudioPending(userId, text, intent);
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

    private TextRouteResult routeSemanticFileGeneration(String userId, String text, SemanticTextIntent intent) {
        if (fileGenerationCommandHandler == null) {
            return TextRouteResult.ignored();
        }
        var result = fileGenerationCommandHandler.handle(userId, intent.effectiveText(text));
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
        String reply = recipeChatService.handle(text);
        return TextRouteResult.handled(reply);
    }
}
