package com.example.ilinkbot.router;

import com.example.ilinkbot.handler.LastReplyVoiceHandler;
import com.example.ilinkbot.handler.FileGenerationCommandHandler;
import com.example.ilinkbot.service.voice.VoiceSwitchHandler;
import com.example.ilinkbot.service.voice.VoiceSwitchResult;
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
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.db.model.EphemeralContext;
import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.service.chat.AgentChatService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.recipe.RecipeChatService;
import com.example.ilinkbot.service.health.HealthPlanningRequestParser;
import com.example.ilinkbot.service.health.HealthPlanningResponseFormatter;
import com.example.ilinkbot.service.health.HealthPlanningService;
import com.example.ilinkbot.service.voice.VoiceReplyService;
import com.example.ilinkbot.routing.SkillMessagePipeline;
import java.util.Optional;
import java.time.Duration;
import java.time.Instant;
import java.time.Clock;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import com.example.ilinkbot.model.health.HealthPlanningResult;

@Slf4j
@Component
public class TextMessageRouter {

    private static final String AUDIO_PENDING_REPLY = "好呀，下一段语音发来后我会帮你认真听一听。";
    private static final String VOICE_PENDING_CANCELLED_REPLY = "已取消这次语音回答。";
    private static final Duration VOICE_QUESTION_TTL = Duration.ofMinutes(2);
    private static final Set<String> VOICE_PENDING_CANCEL_WORDS = Set.of("取消", "算了", "不用了", "不需要");
    private static final String CONTEXT_TYPE_HEALTH = "HEALTH_PLANNING";
    private static final String CONTEXT_TYPE_VOICE_QUESTION = "VOICE_QUESTION";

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
    private final HealthPlanningRequestParser healthPlanningRequestParser;
    private final HealthPlanningService healthPlanningService;
    private final HealthPlanningResponseFormatter healthPlanningResponseFormatter;
    private final FastTextRouteClassifier fastTextRouteClassifier;
    private final ObjectProvider<SkillMessagePipeline> skillPipelineProvider;
    private final EphemeralContextStore ephemeralContextStore;

    @Value("${follow-up.context-ttl:10m}")
    private Duration healthContextTtl = Duration.ofMinutes(10);
    private Clock clock = Clock.systemUTC();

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
            EphemeralContextStore ephemeralContextStore,
            RecipeChatService recipeChatService,
            HealthPlanningRequestParser healthPlanningRequestParser,
            HealthPlanningService healthPlanningService,
            HealthPlanningResponseFormatter healthPlanningResponseFormatter,
            FastTextRouteClassifier fastTextRouteClassifier,
            ObjectProvider<SkillMessagePipeline> skillPipelineProvider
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
        this.ephemeralContextStore = ephemeralContextStore;
        this.recipeChatService = recipeChatService;
        this.healthPlanningRequestParser = healthPlanningRequestParser;
        this.healthPlanningService = healthPlanningService;
        this.healthPlanningResponseFormatter = healthPlanningResponseFormatter;
        this.fastTextRouteClassifier = fastTextRouteClassifier;
        this.skillPipelineProvider = skillPipelineProvider;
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
                ephemeralContextStore.save(userId, CONTEXT_TYPE_VOICE_QUESTION, "",
                        "1", null, null, VOICE_QUESTION_TTL, Instant.now(clock));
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

        SkillMessagePipeline skillPipeline = skillPipelineProvider.getIfAvailable();
        if (skillPipeline != null) {
            Optional<TextRouteResult> skillResult = skillPipeline.route(
                    userId, text, contextToken, inboundMessageId);
            if (skillResult.isPresent()) {
                return skillResult.get();
            }
        }

        // A weekly publishing request may also contain words such as “菜单” and
        // “预算”, but it must never be consumed by the local dinner-planning flow.
        if (isWeeklyPublishingRequest(text)) {
            log.info("流程=路由 步骤=命中周计划发布请求 输入字符数={}", text.length());
            return TextRouteResult.handled(agentChatService.chat(userId, text, inboundMessageId));
        }

        if (supportsHealthPlanningContext(userId, text)) {
            log.info("流程=路由 步骤=命中健康规划上下文 输入字符数={}", text.length());
            return routeHealthPlanning(userId, text);
        }

        if (recipeChatService != null && recipeChatService.supportsContextualRequest(userId, text)) {
            log.info("流程=路由 步骤=命中晚餐上下文 输入字符数={}", text.length());
            return routeRecipe(userId, text);
        }

        if (isExplicitSingleToolRequest(text)) {
            log.info("流程=路由 步骤=命中单工具请求 输入字符数={}", text.length());
            return TextRouteResult.handled(agentChatService.chat(userId, text, inboundMessageId));
        }

        // 查询类请求：查看健康档案/信息等，直接走 AgentChatService
        if (isQueryViewProfile(text)) {
            log.info("流向=路由 步骤=查询类请求（健康信息），走AgentChatService");
            return TextRouteResult.handled(agentChatService.chat(userId, text, inboundMessageId));
        }

        if (recipeChatService != null && isExplicitDinnerPlanning(text)) {
            log.info("流程=路由 步骤=命中本地晚餐规划 输入字符数={}", text.length());
            return routeRecipe(userId, text);
        }

        // 同时涉及运动和饮食时直接使用本地健康规划编排。
        if (isExplicitCombinedHealthPlanning(text)) {
            log.info("流向=路由 步骤=健康编排入口 输入字符数={}", text == null ? 0 : text.length());
            long startedAt = System.nanoTime();
            log.info("Text route selected routePath=HEALTH_LOCAL source=combined-health textLength={}", text.length());
            TextRouteResult result = routeHealthPlanning(userId, text);
            log.info("Text route completed routePath=HEALTH_LOCAL elapsedMs={}", elapsedMillis(startedAt));
            return result;
        }

        long routeStartedAt = System.nanoTime();
        FastTextRoute fastRoute = fastTextRouteClassifier.classify(text);
        log.info("Text route selected routePath={} source=fast-classifier textLength={} routingElapsedMs={}",
                fastRoute, text.length(), elapsedMillis(routeStartedAt));
        return switch (fastRoute) {
            case PLAIN_CHAT -> TextRouteResult.handled(
                    agentChatService.chatPlain(userId, text, inboundMessageId));
            case TOOL_AGENT -> TextRouteResult.handled(
                    agentChatService.chat(userId, text, inboundMessageId));
            case SEMANTIC_FALLBACK -> routeSemanticFallback(
                    userId, text, contextToken, inboundMessageId);
        };
    }

    private boolean consumePendingVoiceQuestion(String userId) {
        Optional<EphemeralContext> row = ephemeralContextStore.find(userId, CONTEXT_TYPE_VOICE_QUESTION);
        if (row.isEmpty()) {
            return false;
        }
        boolean live = row.get().expiresAt().isAfter(Instant.now(clock));
        ephemeralContextStore.delete(userId, CONTEXT_TYPE_VOICE_QUESTION);
        return live;
    }

    private boolean isExplicitDinnerPlanning(String text) {
        if (containsAny(text, "不安排菜单", "不要安排菜单", "不生成菜单", "不要生成菜单",
                "只计算营养", "只做营养计算", "只计算采购", "只算采购")) {
            return false;
        }
        boolean meal = containsAny(text, "吃什么", "晚餐", "菜单", "菜谱", "冰箱");
        boolean planning = containsAny(text, "安排", "规划", "计划", "帮我");
        boolean workout = containsAny(text, "运动", "训练", "健身", "跑步", "游泳", "骑行", "练什么");
        return meal && planning && !workout;
    }

    private boolean isWeeklyPublishingRequest(String text) {
        boolean weekly = containsAny(text, "一周", "本周", "周计划", "七天");
        boolean publishing = containsAny(text, "发布", "定时", "小红书");
        return (weekly && publishing)
                || containsAny(text, "确认发布本周计划", "确认发布周计划", "重新生成一周计划", "重新安排一周");
    }

    private boolean isExplicitSingleToolRequest(String text) {
        if (isExplicitCombinedHealthPlanning(text)) return false;

        boolean calculation = containsAny(text, "计算", "估算", "算一下", "算出", "查询", "查看", "列出");
        boolean nutrition = containsAny(text, "营养", "总热量", "蛋白质", "脂肪", "碳水", "纤维");
        boolean grocery = containsAny(text, "采购清单", "采购缺口", "缺口采购", "采购价格", "预算估价");
        boolean dailyIntake = containsAny(text, "参考摄入热量", "每日摄入热量", "每天的参考摄入",
                "每日能量摄入", "基础代谢");
        boolean exerciseEnergy = containsAny(text, "运动消耗", "消耗多少热量", "消耗多少", "预计消耗");
        boolean pantryUpdate = containsAny(text, "冰箱", "库存")
                && containsAny(text, "加入", "添加", "放入", "存入", "补充",
                        "设置", "更新", "消耗", "用掉", "删除", "移除");

        return pantryUpdate
                || dailyIntake
                || (calculation && nutrition)
                || (calculation && grocery)
                || (calculation && exerciseEnergy);
    }

    private boolean isExplicitCombinedHealthPlanning(String text) {
        boolean meal = containsAny(text, "吃什么", "晚餐", "饮食", "菜单", "冰箱", "菜谱");
        boolean workout = containsAny(text, "运动", "训练", "健身", "跑步", "游泳", "骑行", "练什么");
        boolean planning = containsAny(text, "安排", "规划", "计划", "帮我");
        return meal && workout && planning;
    }

    private boolean supportsHealthPlanningContext(String userId, String text) {
        HealthPlanningContext context = activeHealthContext(userId);
        if (context == null) return false;
        if (!context.complete()) return containsAny(text, "人", "分钟", "小时", "器械", "健身房", "家里");
        return containsAny(text, "换一道菜", "换个菜", "换个运动", "换一项运动", "改成",
                "调整为", "不吃辣", "低强度", "中等强度", "高强度", "无器械");
    }

    private HealthPlanningContext activeHealthContext(String userId) {
        Optional<EphemeralContext> row = ephemeralContextStore.find(userId, CONTEXT_TYPE_HEALTH);
        if (row.isEmpty()) {
            return null;
        }
        if (!row.get().expiresAt().isAfter(Instant.now(clock))) {
            ephemeralContextStore.delete(userId, CONTEXT_TYPE_HEALTH);
            return null;
        }
        StoredHealthContext stored = ephemeralContextStore.readPayload(row.get(), StoredHealthContext.class);
        return new HealthPlanningContext(stored.request(), stored.complete(), row.get().expiresAt());
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    private TextRouteResult routeSemanticFallback(
            String userId,
            String text,
            String contextToken,
            String inboundMessageId
    ) {
        long startedAt = System.nanoTime();
        TextRouteResult semanticResult = routeBySemanticIntent(userId, text, contextToken, inboundMessageId);
        log.info("Text route semantic fallback completed handled={} elapsedMs={}",
                semanticResult.handled(), elapsedMillis(startedAt));
        return semanticResult.handled()
                ? semanticResult
                : TextRouteResult.handled(agentChatService.chatPlain(userId, text, inboundMessageId));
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
            case ACTIVITY_RECORD, WORKOUT_PLANNING, AGENT ->
                    TextRouteResult.handled(agentChatService.chat(userId, text, inboundMessageId));
            case HEALTH_PLANNING -> routeHealthPlanning(userId, intent.effectiveText(text));
            case DINNER_PLANNING -> routeRecipe(userId, intent.effectiveText(text));
            case RECIPE -> routeRecipe(userId, text);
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

    private TextRouteResult routeRecipe(String userId, String text) {
        String reply = recipeChatService.handle(userId, text);
        return TextRouteResult.handled(reply);
    }

    private TextRouteResult routeHealthPlanning(String userId, String text) {
        HealthPlanningContext previous = activeHealthContext(userId);
        var parsed = healthPlanningRequestParser.parse(text, previous == null ? null : previous.request());
        if (parsed.request() != null) {
            ephemeralContextStore.save(userId, CONTEXT_TYPE_HEALTH, "",
                    new StoredHealthContext(parsed.request(), parsed.complete()), null, null,
                    healthContextTtl, Instant.now(clock));
        }
        if (!parsed.success() || !parsed.complete()) {
            return TextRouteResult.handled(healthPlanningResponseFormatter.missing(parsed));
        }
        HealthPlanningResult result = healthPlanningService.plan(userId, parsed.request());
        if (result == null) {
            log.warn("Health planning returned no result routePath=HEALTH_LOCAL");
            return TextRouteResult.handled("健康规划暂时没有完成，请稍后重试。");
        }
        return TextRouteResult.handled(healthPlanningResponseFormatter.format(result));
    }

    private boolean isQueryViewProfile(String text) {
        if (!containsAny(text, "查看", "查询", "显示")) return false;
        return containsAny(text, "档案", "我的健康", "信息", "资料", "数据", "记录");
    }

    private long elapsedMillis(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    private record HealthPlanningContext(
            HealthPlanningRequest request,
            boolean complete,
            Instant expiresAt
    ) {}

    private record StoredHealthContext(HealthPlanningRequest request, boolean complete) {
    }

    void configureHealthContextForTest(Duration ttl, Clock testClock) {
        this.healthContextTtl = ttl;
        this.clock = testClock;
    }
}
