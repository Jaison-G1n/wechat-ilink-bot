package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.agent.AgentExecutionContext;
import com.example.ilinkbot.agent.AgentExecutionContextHolder;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class AgentChatService {

    static final String USER_ID_CONTEXT_KEY = "userId";
    public static final String CURRENT_MESSAGE_CONTEXT_KEY = "currentMessage";

    private static final int MAX_HISTORY_MESSAGES = 20;
    private static final String EMPTY_MESSAGE_REPLY = "我还没有收到有效内容";

    private final ChatClient agentChatClient;
    private final ChatClient plainChatClient;
    private final LargeLanguageModelProperties properties;
    private final ChatMessagePersistenceService chatMessagePersistenceService;
    private final AgentLoopGuard agentLoopGuard;
    private final ExecutorService agentLoopExecutor;
    private final BotUserResolver botUserResolver;

    public AgentChatService(
            @Qualifier("agentChatClient") ChatClient agentChatClient,
            @Qualifier("plainChatClient") ChatClient plainChatClient,
            LargeLanguageModelProperties properties,
            ChatMessagePersistenceService chatMessagePersistenceService,
            AgentLoopGuard agentLoopGuard,
            @Qualifier("agentLoopExecutor") ExecutorService agentLoopExecutor,
            BotUserResolver botUserResolver
    ) {
        this.agentChatClient = agentChatClient;
        this.plainChatClient = plainChatClient;
        this.properties = properties;
        this.chatMessagePersistenceService = chatMessagePersistenceService;
        this.agentLoopGuard = agentLoopGuard;
        this.agentLoopExecutor = agentLoopExecutor;
        this.botUserResolver = botUserResolver;
    }

    public String chat(String userId, String message, String currentExternalMessageId) {
        return chat(agentChatClient, properties.getModel(), "TOOL_AGENT", true,
                userId, message, currentExternalMessageId);
    }

    public String chatPlain(String userId, String message, String currentExternalMessageId) {
        return chat(plainChatClient, properties.getPlainModel(), "PLAIN_CHAT", false,
                userId, message, currentExternalMessageId);
    }

    private String chat(
            ChatClient chatClient,
            String model,
            String routePath,
            boolean toolsEnabled,
            String userId,
            String message,
            String currentExternalMessageId
    ) {
        AgentExecutionContext executionContext = toolsEnabled
                ? createExecutionContext(userId) : null;
        if (!StringUtils.hasText(message)) {
            return EMPTY_MESSAGE_REPLY;
        }
        if (!StringUtils.hasText(properties.getApiKey())) {
            log.error("Agent chat model API key is not configured");
            return LargeLanguageModelService.FALLBACK_REPLY;
        }

        log.info("Chat request start routePath={} model={} userHash={} textLength={}",
                routePath, model, mask(userId), message.length());
        long startedAt = System.nanoTime();
        try {
            List<Message> messages = conversationMessages(userId, message, currentExternalMessageId);
            Map<String, Object> toolContext = new HashMap<>();
            if (StringUtils.hasText(userId)) {
                toolContext.put(USER_ID_CONTEXT_KEY, userId);
            }
            // 只给本地工具作为兜底解析依据，不写入日志，也不允许模型指定此上下文字段。
            toolContext.put(CURRENT_MESSAGE_CONTEXT_KEY, message);
            log.info(
                    "Spring AI chat request started routePath={} model={} inputCodePointLength={} historyMessageCount={}",
                    routePath,
                    model,
                    codePointLength(message),
                    messages.size() - 1
            );

            String reply = toolsEnabled
                    ? callAgentWithBoundaries(chatClient, messages, toolContext, routePath, model,
                            executionContext)
                    : chatClient.prompt().messages(messages).call().content();

            log.info(
                    "Spring AI chat request completed routePath={} model={} outputCodePointLength={} elapsedMs={}",
                    routePath,
                    model,
                    codePointLength(reply),
                    elapsedMillis(startedAt)
            );
            log.info("Chat response completed routePath={} userHash={} replyLength={}",
                    routePath, mask(userId), reply == null ? 0 : reply.length());
            return StringUtils.hasText(reply) ? reply : LargeLanguageModelService.FALLBACK_REPLY;
        } catch (RuntimeException exception) {
            log.warn(
                    "Spring AI chat request failed routePath={} model={} exceptionType={} elapsedMs={}",
                    routePath,
                    model,
                    exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt)
            );
            log.debug("Spring AI agent request failure detail", exception);
            return LargeLanguageModelService.FALLBACK_REPLY;
        }
    }

    private AgentExecutionContext createExecutionContext(String userId) {
        Long databaseUserId = null;
        try {
            databaseUserId = botUserResolver.requireDatabaseUserId(userId);
        } catch (RuntimeException ignored) {
            // 未认证用户仍可走 agent，但不参与缓存隔离
        }
        return new AgentExecutionContext(
                java.util.UUID.randomUUID().toString(),
                java.util.UUID.randomUUID().toString(),
                null,
                databaseUserId,
                null,
                "agent-" + java.util.UUID.randomUUID(),
                null,
                java.time.Instant.now());
    }

    private String callAgentWithBoundaries(
            ChatClient chatClient,
            List<Message> messages,
            Map<String, Object> toolContext,
            String routePath,
            String model,
            AgentExecutionContext executionContext
    ) {
        Future<AgentCallResult> future = agentLoopExecutor.submit(() -> {
            AgentExecutionContextHolder.set(executionContext);
            try {
                agentLoopGuard.begin(routePath, model);
                try {
                    String reply = chatClient.prompt()
                            .messages(messages)
                            .toolContext(toolContext)
                            .call()
                            .content();
                    return new AgentCallResult(reply, agentLoopGuard.end());
                } catch (RuntimeException exception) {
                    agentLoopGuard.end();
                    throw exception;
                }
            } finally {
                AgentExecutionContextHolder.clear();
            }
        });
        try {
            AgentCallResult result = future.get(properties.getAgentTimeout().toMillis(), TimeUnit.MILLISECONDS);
            log.info("Agent tool loop completed routePath={} model={} iterations={} toolCalls={} limitReached={}",
                    routePath, model, result.loopResult().iterations(), result.loopResult().toolCalls(),
                    result.loopResult().limitReached());
            return result.reply();
        } catch (TimeoutException exception) {
            future.cancel(true);
            log.warn("Agent tool loop timed out routePath={} model={} timeoutMs={}",
                    routePath, model, properties.getAgentTimeout().toMillis());
            return LargeLanguageModelService.FALLBACK_REPLY;
        } catch (InterruptedException exception) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return LargeLanguageModelService.FALLBACK_REPLY;
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(cause);
        }
    }

    private record AgentCallResult(String reply, AgentLoopGuard.LoopResult loopResult) {
    }

    private List<Message> conversationMessages(
            String userId,
            String currentMessage,
            String currentExternalMessageId
    ) {
        List<ChatMessageRecord> history = loadHistory(userId, currentExternalMessageId);
        if (!StringUtils.hasText(currentExternalMessageId)
                && !history.isEmpty()
                && isCurrentInboundMessage(history.getLast(), currentMessage)) {
            history = history.subList(0, history.size() - 1);
        }

        List<Message> messages = new ArrayList<>(history.size() + 1);
        history.stream().map(this::toMessage).forEach(messages::add);
        messages.add(new UserMessage(currentMessage));
        return List.copyOf(messages);
    }

    private List<ChatMessageRecord> loadHistory(String userId, String currentExternalMessageId) {
        if (!StringUtils.hasText(userId)) {
            return List.of();
        }
        try {
            return chatMessagePersistenceService.findRecentTextConversation(
                    userId,
                    currentExternalMessageId,
                    MAX_HISTORY_MESSAGES
            );
        } catch (RuntimeException exception) {
            log.warn(
                    "Conversation history unavailable historyUnavailable=true user={} exceptionType={}",
                    mask(userId),
                    exception.getClass().getSimpleName()
            );
            log.debug("Conversation history query failed", exception);
            return List.of();
        }
    }

    private Message toMessage(ChatMessageRecord record) {
        return record.direction() == MessageDirection.INBOUND
                ? new UserMessage(record.content())
                : new AssistantMessage(record.content());
    }

    private boolean isCurrentInboundMessage(ChatMessageRecord record, String currentMessage) {
        return record.direction() == MessageDirection.INBOUND && record.content().equals(currentMessage);
    }

    private long elapsedMillis(long startedAt) {
        return java.time.Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    private int codePointLength(String value) {
        return value == null ? 0 : value.codePointCount(0, value.length());
    }

    private String mask(String userId) {
        return userId == null ? "unknown" : Integer.toHexString(userId.hashCode());
    }

}
