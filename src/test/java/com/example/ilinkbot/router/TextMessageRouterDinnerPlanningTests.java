package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;

import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.handler.FileGenerationCommandHandler;
import com.example.ilinkbot.handler.ImageGenerationCommandHandler;
import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.VoiceReplyCommandHandler;
import com.example.ilinkbot.intent.AudioIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntent;
import com.example.ilinkbot.intent.SemanticTextIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntentType;
import com.example.ilinkbot.intent.VoiceReplyIntent;
import com.example.ilinkbot.intent.VoiceReplyIntentDetector;
import com.example.ilinkbot.service.chat.AgentChatService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.health.HealthPlanningRequestParser;
import com.example.ilinkbot.service.health.HealthPlanningResponseFormatter;
import com.example.ilinkbot.service.health.HealthPlanningService;
import com.example.ilinkbot.service.recipe.RecipeChatService;
import com.example.ilinkbot.service.voice.voiceswitch.VoiceSwitchHandler;
import com.example.ilinkbot.service.voice.voiceswitch.VoiceSwitchResult;
import com.example.ilinkbot.model.health.HealthPlanningParseResult;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.model.health.HealthPlanningResult;
import java.util.List;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TextMessageRouterDinnerPlanningTests {

    @Test
    void explicitDinnerPlanningBypassesIntentModelAndGeneralAgent() {
        ImageGenerationCommandHandler image = mock(ImageGenerationCommandHandler.class);
        AgentChatService agent = mock(AgentChatService.class);
        AudioIntentDetector audio = mock(AudioIntentDetector.class);
        VoiceReplyIntentDetector voiceIntent = mock(VoiceReplyIntentDetector.class);
        VoiceReplyCommandHandler voice = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastVoice = mock(LastReplyVoiceHandler.class);
        SemanticTextIntentDetector semantic = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUp = mock(FollowUpConversationService.class);
        FileGenerationCommandHandler file = mock(FileGenerationCommandHandler.class);
        VoiceSwitchHandler voiceSwitch = mock(VoiceSwitchHandler.class);
        RecipeChatService recipes = mock(RecipeChatService.class);
        when(voiceSwitch.handle(anyString())).thenReturn(VoiceSwitchResult.notSwitched());
        when(followUp.handle(anyString(), anyString())).thenReturn(Optional.empty());
        when(voiceIntent.detect(anyString())).thenReturn(VoiceReplyIntent.none());
        when(recipes.handle(anyString(), anyString())).thenReturn("本地晚餐方案");

        TextMessageRouter router = new TextMessageRouter(image, agent, audio, voiceIntent, voice, lastVoice,
                semantic, followUp, file, voiceSwitch, mock(BotUserPersistenceService.class), recipes,
                mock(HealthPlanningRequestParser.class), mock(HealthPlanningService.class),
                mock(HealthPlanningResponseFormatter.class));
        String text = "今晚三个人吃饭，预算100块，冰箱里有鸡蛋、番茄和白菜，帮我安排两荤一素菜单";

        TextRouteResult result = router.route("wx-user", text, null, null);

        assertThat(result.handled()).isTrue();
        assertThat(result.reply()).isEqualTo("本地晚餐方案");
        verify(recipes).handle("wx-user", text);
        verifyNoInteractions(semantic, agent);
    }

    @Test
    void explicitNutritionCalculationBypassesDinnerPlanning() {
        assertSingleToolRequestUsesAgent(
                "只计算营养，不安排菜单：鸡胸肉200克、米饭150克、西兰花200克。计算总热量、蛋白质、脂肪、碳水和纤维。",
                SemanticTextIntentType.RECIPE);
    }

    @Test
    void explicitShoppingCalculationBypassesRecipePlanning() {
        assertSingleToolRequestUsesAgent(
                "菜谱需要鸡胸肉500克、西兰花400克、鸡蛋200克；现有鸡胸肉200克、西兰花100克。先计算缺口采购清单，再按50元预算估算价格。",
                SemanticTextIntentType.RECIPE);
    }

    @Test
    void explicitPantryUpdateBypassesRecipePlanning() {
        assertSingleToolRequestUsesAgent(
                "请在我的冰箱中加入500克鸡胸肉、400克西兰花、300克番茄、6个鸡蛋和1盒牛奶。",
                SemanticTextIntentType.RECIPE);
    }

    @Test
    void pantryUpdateWithHelpPhraseStillBypassesRecipePlanning() {
        assertSingleToolRequestUsesAgent(
                "帮我把6个鸡蛋加入冰箱。",
                SemanticTextIntentType.DINNER_PLANNING);
    }

    @Test
    void dailyEnergyIntakeCalculationBypassesHealthPlanning() {
        assertSingleToolRequestUsesAgent(
                "根据我的健身档案，计算我减脂期间每天的参考摄入热量。",
                SemanticTextIntentType.HEALTH_PLANNING);
    }

    @Test
    void recentDinnerAdjustmentBypassesIntentModel() {
        ImageGenerationCommandHandler image = mock(ImageGenerationCommandHandler.class);
        AgentChatService agent = mock(AgentChatService.class);
        AudioIntentDetector audio = mock(AudioIntentDetector.class);
        VoiceReplyIntentDetector voiceIntent = mock(VoiceReplyIntentDetector.class);
        VoiceReplyCommandHandler voice = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastVoice = mock(LastReplyVoiceHandler.class);
        SemanticTextIntentDetector semantic = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUp = mock(FollowUpConversationService.class);
        FileGenerationCommandHandler file = mock(FileGenerationCommandHandler.class);
        VoiceSwitchHandler voiceSwitch = mock(VoiceSwitchHandler.class);
        RecipeChatService recipes = mock(RecipeChatService.class);
        when(voiceSwitch.handle(anyString())).thenReturn(VoiceSwitchResult.notSwitched());
        when(followUp.handle(anyString(), anyString())).thenReturn(Optional.empty());
        when(voiceIntent.detect(anyString())).thenReturn(VoiceReplyIntent.none());
        when(recipes.supportsContextualRequest("wx-user", "换一道素菜")).thenReturn(true);
        when(recipes.handle("wx-user", "换一道素菜")).thenReturn("已更换素菜");
        TextMessageRouter router = new TextMessageRouter(image, agent, audio, voiceIntent, voice, lastVoice,
                semantic, followUp, file, voiceSwitch, mock(BotUserPersistenceService.class), recipes,
                mock(HealthPlanningRequestParser.class), mock(HealthPlanningService.class),
                mock(HealthPlanningResponseFormatter.class));

        TextRouteResult result = router.route("wx-user", "换一道素菜", null, null);

        assertThat(result.reply()).isEqualTo("已更换素菜");
        verify(recipes).handle("wx-user", "换一道素菜");
        verifyNoInteractions(semantic, agent);
    }

    @Test
    void partialHealthPlanContinuesWhenUserOnlyRepliesWithPeopleCount() {
        ImageGenerationCommandHandler image = mock(ImageGenerationCommandHandler.class);
        AgentChatService agent = mock(AgentChatService.class);
        AudioIntentDetector audio = mock(AudioIntentDetector.class);
        VoiceReplyIntentDetector voiceIntent = mock(VoiceReplyIntentDetector.class);
        VoiceReplyCommandHandler voice = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastVoice = mock(LastReplyVoiceHandler.class);
        SemanticTextIntentDetector semantic = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUp = mock(FollowUpConversationService.class);
        FileGenerationCommandHandler file = mock(FileGenerationCommandHandler.class);
        VoiceSwitchHandler voiceSwitch = mock(VoiceSwitchHandler.class);
        RecipeChatService recipes = mock(RecipeChatService.class);
        HealthPlanningRequestParser parser = mock(HealthPlanningRequestParser.class);
        HealthPlanningService healthPlanning = mock(HealthPlanningService.class);
        HealthPlanningResponseFormatter formatter = mock(HealthPlanningResponseFormatter.class);
        when(voiceSwitch.handle(anyString())).thenReturn(VoiceSwitchResult.notSwitched());
        when(followUp.handle(anyString(), anyString())).thenReturn(Optional.empty());
        when(voiceIntent.detect(anyString())).thenReturn(VoiceReplyIntent.none());
        String firstText = "我们今晚有40分钟，帮忙安排吃什么和练什么";
        String secondText = "3个人";
        HealthPlanningRequest partial = healthRequest(null, 40);
        HealthPlanningRequest complete = healthRequest(3, 40);
        when(semantic.detect(firstText)).thenReturn(
                new SemanticTextIntent(SemanticTextIntentType.HEALTH_PLANNING, firstText));
        when(parser.parse(firstText, null)).thenReturn(new HealthPlanningParseResult(
                true, false, partial, List.of("peopleCount"), List.of(), null, null));
        when(parser.parse(secondText, partial)).thenReturn(new HealthPlanningParseResult(
                true, true, complete, List.of(), List.of(), null, null));
        HealthPlanningResult result = mock(HealthPlanningResult.class);
        when(healthPlanning.plan("wx-user", complete)).thenReturn(result);
        when(formatter.missing(any())).thenReturn("这次一共几个人？");
        when(formatter.format(result)).thenReturn("健康规划完成");
        TextMessageRouter router = new TextMessageRouter(image, agent, audio, voiceIntent, voice, lastVoice,
                semantic, followUp, file, voiceSwitch, mock(BotUserPersistenceService.class), recipes,
                parser, healthPlanning, formatter);

        assertThat(router.route("wx-user", firstText, null, null).reply()).isEqualTo("这次一共几个人？");
        assertThat(router.route("wx-user", secondText, null, null).reply()).isEqualTo("健康规划完成");

        verify(semantic, times(1)).detect(firstText);
        verify(semantic, never()).detect(secondText);
        verify(healthPlanning).plan("wx-user", complete);
        verifyNoInteractions(agent);
    }

    @Test
    void expiredHealthContextDoesNotConsumeAShortReply() {
        ImageGenerationCommandHandler image = mock(ImageGenerationCommandHandler.class);
        AgentChatService agent = mock(AgentChatService.class);
        AudioIntentDetector audio = mock(AudioIntentDetector.class);
        VoiceReplyIntentDetector voiceIntent = mock(VoiceReplyIntentDetector.class);
        VoiceReplyCommandHandler voice = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastVoice = mock(LastReplyVoiceHandler.class);
        SemanticTextIntentDetector semantic = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUp = mock(FollowUpConversationService.class);
        FileGenerationCommandHandler file = mock(FileGenerationCommandHandler.class);
        VoiceSwitchHandler voiceSwitch = mock(VoiceSwitchHandler.class);
        RecipeChatService recipes = mock(RecipeChatService.class);
        HealthPlanningRequestParser parser = mock(HealthPlanningRequestParser.class);
        HealthPlanningService healthPlanning = mock(HealthPlanningService.class);
        HealthPlanningResponseFormatter formatter = mock(HealthPlanningResponseFormatter.class);
        when(voiceSwitch.handle(anyString())).thenReturn(VoiceSwitchResult.notSwitched());
        when(followUp.handle(anyString(), anyString())).thenReturn(Optional.empty());
        when(voiceIntent.detect(anyString())).thenReturn(VoiceReplyIntent.none());
        String firstText = "我们今晚有40分钟，帮忙安排吃什么和练什么";
        HealthPlanningRequest partial = healthRequest(null, 40);
        when(semantic.detect(firstText)).thenReturn(
                new SemanticTextIntent(SemanticTextIntentType.HEALTH_PLANNING, firstText));
        when(parser.parse(firstText, null)).thenReturn(new HealthPlanningParseResult(
                true, false, partial, List.of("peopleCount"), List.of(), null, null));
        when(formatter.missing(any())).thenReturn("这次一共几个人？");
        when(semantic.detect("3个人")).thenReturn(SemanticTextIntent.chat());
        when(agent.chat("wx-user", "3个人", null)).thenReturn("普通回复");
        TextMessageRouter router = new TextMessageRouter(image, agent, audio, voiceIntent, voice, lastVoice,
                semantic, followUp, file, voiceSwitch, mock(BotUserPersistenceService.class), recipes,
                parser, healthPlanning, formatter);
        Instant started = Instant.parse("2026-07-24T12:00:00Z");
        router.configureHealthContextForTest(Duration.ofSeconds(1), Clock.fixed(started, ZoneOffset.UTC));
        router.route("wx-user", firstText, null, null);
        router.configureHealthContextForTest(Duration.ofSeconds(1),
                Clock.fixed(started.plusSeconds(2), ZoneOffset.UTC));

        assertThat(router.route("wx-user", "3个人", null, null).reply()).isEqualTo("普通回复");
        verify(parser, never()).parse("3个人", partial);
        verify(agent).chat("wx-user", "3个人", null);
    }

    private HealthPlanningRequest healthRequest(Integer people, Integer minutes) {
        return new HealthPlanningRequest(people, minutes, null, List.of(), null, null, null, null,
                List.of(), List.of(), false, false, "health planning");
    }

    private void assertSingleToolRequestUsesAgent(String text, SemanticTextIntentType modelIntent) {
        ImageGenerationCommandHandler image = mock(ImageGenerationCommandHandler.class);
        AgentChatService agent = mock(AgentChatService.class);
        AudioIntentDetector audio = mock(AudioIntentDetector.class);
        VoiceReplyIntentDetector voiceIntent = mock(VoiceReplyIntentDetector.class);
        VoiceReplyCommandHandler voice = mock(VoiceReplyCommandHandler.class);
        LastReplyVoiceHandler lastVoice = mock(LastReplyVoiceHandler.class);
        SemanticTextIntentDetector semantic = mock(SemanticTextIntentDetector.class);
        FollowUpConversationService followUp = mock(FollowUpConversationService.class);
        FileGenerationCommandHandler file = mock(FileGenerationCommandHandler.class);
        VoiceSwitchHandler voiceSwitch = mock(VoiceSwitchHandler.class);
        RecipeChatService recipes = mock(RecipeChatService.class);
        HealthPlanningRequestParser parser = mock(HealthPlanningRequestParser.class);
        HealthPlanningService healthPlanning = mock(HealthPlanningService.class);
        HealthPlanningResponseFormatter formatter = mock(HealthPlanningResponseFormatter.class);
        when(voiceSwitch.handle(anyString())).thenReturn(VoiceSwitchResult.notSwitched());
        when(followUp.handle(anyString(), anyString())).thenReturn(Optional.empty());
        when(voiceIntent.detect(anyString())).thenReturn(VoiceReplyIntent.none());
        when(semantic.detect(text)).thenReturn(new SemanticTextIntent(modelIntent, text));
        when(agent.chat("wx-user", text, null)).thenReturn("工具结果");

        TextMessageRouter router = new TextMessageRouter(image, agent, audio, voiceIntent, voice, lastVoice,
                semantic, followUp, file, voiceSwitch, mock(BotUserPersistenceService.class), recipes,
                parser, healthPlanning, formatter);

        TextRouteResult result = router.route("wx-user", text, null, null);

        assertThat(result.handled()).isTrue();
        assertThat(result.reply()).isEqualTo("工具结果");
        verify(agent).chat("wx-user", text, null);
        verify(recipes, never()).handle(anyString(), anyString());
        verifyNoInteractions(parser, healthPlanning, formatter);
    }
}
