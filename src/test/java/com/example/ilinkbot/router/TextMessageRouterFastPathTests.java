package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.handler.FileGenerationCommandHandler;
import com.example.ilinkbot.handler.ImageGenerationCommandHandler;
import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.VoiceReplyCommandHandler;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntent;
import com.example.ilinkbot.intent.SemanticTextIntentDetector;
import com.example.ilinkbot.intent.VoiceReplyIntent;
import com.example.ilinkbot.intent.VoiceReplyIntentDetector;
import com.example.ilinkbot.model.health.HealthPlanningParseResult;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.model.health.HealthPlanningResult;
import com.example.ilinkbot.service.chat.AgentChatService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.health.HealthPlanningRequestParser;
import com.example.ilinkbot.service.health.HealthPlanningResponseFormatter;
import com.example.ilinkbot.service.health.HealthPlanningService;
import com.example.ilinkbot.service.recipe.RecipeChatService;
import com.example.ilinkbot.service.voice.VoiceSwitchHandler;
import com.example.ilinkbot.service.voice.VoiceSwitchResult;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import com.example.ilinkbot.routing.SkillMessagePipeline;

class TextMessageRouterFastPathTests {

    private final ImageGenerationCommandHandler imageHandler = mock(ImageGenerationCommandHandler.class);
    private final AgentChatService chatService = mock(AgentChatService.class);
    private final AudioIntentDetector audioIntentDetector = mock(AudioIntentDetector.class);
    private final VoiceReplyIntentDetector voiceIntentDetector = mock(VoiceReplyIntentDetector.class);
    private final VoiceReplyCommandHandler voiceReplyHandler = mock(VoiceReplyCommandHandler.class);
    private final LastReplyVoiceHandler lastReplyHandler = mock(LastReplyVoiceHandler.class);
    private final SemanticTextIntentDetector semanticDetector = mock(SemanticTextIntentDetector.class);
    private final FollowUpConversationService followUpService = mock(FollowUpConversationService.class);
    private final FileGenerationCommandHandler fileHandler = mock(FileGenerationCommandHandler.class);
    private final VoiceSwitchHandler voiceSwitchHandler = mock(VoiceSwitchHandler.class);
    private final BotUserPersistenceService userPersistenceService = mock(BotUserPersistenceService.class);
    private final EphemeralContextStore ephemeralContextStore = mock(EphemeralContextStore.class);
    private final RecipeChatService recipeService = mock(RecipeChatService.class);
    private final HealthPlanningRequestParser healthParser = mock(HealthPlanningRequestParser.class);
    private final HealthPlanningService healthService = mock(HealthPlanningService.class);
    private final HealthPlanningResponseFormatter healthFormatter = mock(HealthPlanningResponseFormatter.class);

    private TextMessageRouter router;

    @BeforeEach
    void setUp() {
        when(voiceSwitchHandler.handle(anyString())).thenReturn(VoiceSwitchResult.notSwitched());
        when(followUpService.handle(anyString(), anyString())).thenReturn(Optional.empty());
        when(voiceIntentDetector.detect(anyString())).thenReturn(VoiceReplyIntent.none());
        when(audioIntentDetector.registerPendingIfNeeded(anyString(), anyString())).thenReturn(false);
        when(fileHandler.supports(anyString())).thenReturn(false);
        when(imageHandler.supports(anyString(), anyString())).thenReturn(false);
        when(recipeService.supportsContextualRequest(anyString(), anyString())).thenReturn(false);
        when(chatService.chatPlain(anyString(), anyString(), isNull())).thenReturn("plain reply");
        when(chatService.chat(anyString(), anyString(), isNull())).thenReturn("agent reply");

        router = new TextMessageRouter(
                imageHandler,
                chatService,
                audioIntentDetector,
                voiceIntentDetector,
                voiceReplyHandler,
                lastReplyHandler,
                semanticDetector,
                followUpService,
                fileHandler,
                voiceSwitchHandler,
                userPersistenceService,
                ephemeralContextStore,
                recipeService,
                healthParser,
                healthService,
                healthFormatter,
                new FastTextRouteClassifier(),
                emptyPipelineProvider()
        );
    }

    private static ObjectProvider<SkillMessagePipeline> emptyPipelineProvider() {
        return new ObjectProvider<SkillMessagePipeline>() {
            @Override
            public SkillMessagePipeline getObject() {
                return null;
            }

            @Override
            public SkillMessagePipeline getObject(Object... args) {
                return null;
            }

            @Override
            public SkillMessagePipeline getIfAvailable() {
                return null;
            }

            @Override
            public SkillMessagePipeline getIfUnique() {
                return null;
            }

            @Override
            public java.util.stream.Stream<SkillMessagePipeline> stream() {
                return java.util.stream.Stream.empty();
            }

            @Override
            public java.util.stream.Stream<SkillMessagePipeline> orderedStream() {
                return java.util.stream.Stream.empty();
            }

            @Override
            public java.util.Iterator<SkillMessagePipeline> iterator() {
                return java.util.Collections.emptyIterator();
            }
        };
    }

    @Test
    void ordinaryChatSkipsSemanticClassificationAndToolAgent() {
        TextRouteResult result = router.route("user-1", "你好");

        assertThat(result.reply()).isEqualTo("plain reply");
        verify(chatService).chatPlain("user-1", "你好", null);
        verify(chatService, never()).chat(anyString(), anyString(), isNull());
        verify(semanticDetector, never()).detect(anyString());
    }

    @Test
    void explicitToolRequestSkipsSemanticClassification() {
        TextRouteResult result = router.route("user-1", "南京天气怎么样");

        assertThat(result.reply()).isEqualTo("agent reply");
        verify(chatService).chat("user-1", "南京天气怎么样", null);
        verify(chatService, never()).chatPlain(anyString(), anyString(), isNull());
        verify(semanticDetector, never()).detect(anyString());
    }

    @Test
    void weeklyPublishingRequestTakesPriorityOverDinnerPlanning() {
        String text = "请重新生成从2026-08-03开始的一周健康菜单，预算100元，每天20:00定时发布到小红书";

        TextRouteResult result = router.route("user-1", text);

        assertThat(result.reply()).isEqualTo("agent reply");
        verify(chatService).chat("user-1", text, null);
        verify(recipeService, never()).handle(anyString(), anyString());
    }

    @Test
    void ambiguousCapabilityRequestUsesSemanticFallbackOnce() {
        String text = "把上面的内容整理成可下载的东西";
        when(semanticDetector.detect(text)).thenReturn(SemanticTextIntent.chat());

        TextRouteResult result = router.route("user-1", text);

        assertThat(result.reply()).isEqualTo("plain reply");
        verify(semanticDetector).detect(text);
        verify(chatService).chatPlain("user-1", text, null);
        verify(chatService, never()).chat(anyString(), anyString(), isNull());
    }

    @Test
    void combinedHealthPlanningUsesLocalServiceOnly() {
        String text = "帮我安排今晚吃什么和运动30分钟，1个人";
        HealthPlanningRequest request = new HealthPlanningRequest(
                1, 30, null, List.of(), null, null, null, null,
                List.of(), List.of(), false, false, text);
        HealthPlanningParseResult parsed = new HealthPlanningParseResult(
                true, true, request, List.of(), List.of(), null, null);
        HealthPlanningResult planned = HealthPlanningResult.failure(
                "HEALTH_PROFILE_REQUIRED", "请先补充健康档案", List.of("healthProfile"), List.of());
        when(healthParser.parse(text, null)).thenReturn(parsed);
        when(healthService.plan("user-1", request)).thenReturn(planned);
        when(healthFormatter.format(planned)).thenReturn("请先补充健康档案");

        TextRouteResult result = router.route("user-1", text);

        assertThat(result.reply()).isEqualTo("请先补充健康档案");
        verify(healthService).plan("user-1", request);
        verify(chatService, never()).chat(anyString(), anyString(), isNull());
        verify(chatService, never()).chatPlain(anyString(), anyString(), isNull());
        verify(semanticDetector, never()).detect(anyString());
    }
}
