package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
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

    static final String TIMEOUT_REPLY = "当前任务执行时间较长，请缩小问题范围后重试。";
    static final String TOOL_LIMIT_REPLY = "任务步骤过多，已停止继续执行。";
    static final String MODEL_ERROR_REPLY = "智能服务暂时异常，请稍后重试。";
    static final String TOOL_ERROR_REPLY = "相关服务暂时不可用，请稍后再试。";
    static final String EMPTY_RESPONSE_REPLY = "智能服务暂时异常，请稍后重试。";
    static final String EXECUTOR_REJECTED_REPLY = "当前请求较多，请稍后再试。";
    static final String API_KEY_MISSING_REPLY = "智能服务配置异常，请联系管理员。";

    private static final int MAX_HISTORY_MESSAGES = 20;
    private static final String EMPTY_MESSAGE_REPLY = "我还没有收到有效内容";
    private static final String TOOL_EXECUTION_EXCEPTION_MODEL = "org.springframework.ai.model.tool.ToolExecutionException";
    private static final String TOOL_EXECUTION_EXCEPTION_TOOL = "org.springframework.ai.tool.ToolExecutionException";
    private static final String TOOL_EXECUTION_EXCEPTION_EXECUTION = "org.springframework.ai.tool.execution.ToolExecutionException";

    private final ChatClient agentChatClient;
    private final ChatClient plainChatClient;
    private final LargeLanguageModelProperties properties;
    private final ChatMessagePersistenceService chatMessagePersistenceService;
    private final AgentLoopGuard agentLoopGuard;
    private final ExecutorService agentLoopExecutor;

    public AgentChatService(
            @Qualifier("agentChatClient") ChatClient agentChatClient,
            @Qualifier("plainChatClient") ChatClient plainChatClient,
            LargeLanguageModelProperties properties,
            ChatMessagePersistenceService chatMessagePersistenceService,
            AgentLoopGuard agentLoopGuard,
            @Qualifier("agentLoopExecutor") ExecutorService agentLoopExecutor
    ) {
        this.agentChatClient = agentChatClient;
        this.plainChatClient = plainChatClient;
        this.properties = properties;
        this.chatMessagePersistenceService = chatMessagePersistenceService;
        this.agentLoopGuard = agentLoopGuard;
        this.agentLoopExecutor = agentLoopExecutor;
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
        if (!StringUtils.hasText(message)) {
            return EMPTY_MESSAGE_REPLY;
        }
        long startedAt = System.nanoTime();
        int inputLength = codePointLength(message);
        String userHash = mask(userId);
        int historyMessageCount = 0;
        AgentLoopGuard.LoopResult loopResult = null;
        AgentFailureCode failureCode = null;
        String reply;

        if (!StringUtils.hasText(properties.getApiKey())) {
            failureCode = AgentFailureCode.AGENT_MODEL_ERROR;
            reply = API_KEY_MISSING_REPLY;
            log.warn("Agent chat request rejected apiKeyMissing=true routePath={} model={} userHash={} inputLength={}",
                    routePath, model, userHash, inputLength);
            logAgentOutcome(routePath, model, userHash, inputLength, 0, null, failureCode, elapsedMillis(startedAt));
            return reply;
        }

        log.info("Chat request start routePath={} model={} userHash={} inputLength={}",
                routePath, model, userHash, inputLength);
        try {
            List<Message> messages = conversationMessages(userId, message, currentExternalMessageId);
            historyMessageCount = messages.size() - 1;
            Map<String, Object> toolContext = toolContext(userId);
            log.info(
                    "Spring AI chat request started routePath={} model={} inputCodePointLength={} historyMessageCount={}",
                    routePath,
                    model,
                    inputLength,
                    historyMessageCount
            );

            AgentCallOutcome outcome = toolsEnabled
                    ? callAgentWithBoundaries(chatClient, messages, toolContext, routePath, model)
                    : plainChat(chatClient, messages);
            reply = outcome.reply();
            loopResult = outcome.loopResult();
            failureCode = outcome.failureCode();
            if (!StringUtils.hasText(reply)) {
                failureCode = AgentFailureCode.AGENT_EMPTY_RESPONSE;
                reply = EMPTY_RESPONSE_REPLY;
            }
        } catch (AgentChatException exception) {
            failureCode = exception.failureCode();
            reply = exception.userMessage();
            loopResult = exception.loopResult();
            log.warn(
                    "Spring AI chat request failed routePath={} model={} failureCode={} exceptionType={} elapsedMs={}",
                    routePath,
                    model,
                    failureCode,
                    exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt)
            );
            log.debug("Spring AI agent request failure detail routePath={}", routePath, exception);
        } catch (RuntimeException exception) {
            failureCode = AgentFailureCode.AGENT_MODEL_ERROR;
            reply = MODEL_ERROR_REPLY;
            log.warn(
                    "Spring AI chat request failed routePath={} model={} failureCode={} exceptionType={} elapsedMs={}",
                    routePath,
                    model,
                    failureCode,
                    exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt)
            );
            log.debug("Spring AI agent request failure detail routePath={}", routePath, exception);
        }
        logAgentOutcome(routePath, model, userHash, inputLength, historyMessageCount,
                loopResult, failureCode, elapsedMillis(startedAt));
        return reply;
    }

    private AgentCallOutcome plainChat(ChatClient chatClient, List<Message> messages) {
        String reply = chatClient.prompt().messages(messages).call().content();
        return AgentCallOutcome.success(reply, null);
    }

    private AgentCallOutcome callAgentWithBoundaries(
            ChatClient chatClient,
            List<Message> messages,
            Map<String, Object> toolContext,
            String routePath,
            String model
    ) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        Future<AgentCallResult> future;
        try {
            future = agentLoopExecutor.submit(() -> {
                agentLoopGuard.begin(routePath, model);
                AtomicBoolean completed = new AtomicBoolean(false);
                try {
                    String reply = chatClient.prompt()
                            .messages(messages)
                            .toolContext(toolContext)
                            .call()
                            .content();
                    completed.set(true);
                    if (cancelled.get()) {
                        return new AgentCallResult(null, agentLoopGuard.timeout());
                    }
                    AgentLoopGuard.LoopResult loopResult = Thread.currentThread().isInterrupted()
                            ? agentLoopGuard.timeout()
                            : agentLoopGuard.end();
                    if (loopResult.limitReached()) {
                        throw new AgentChatException(
                                AgentFailureCode.AGENT_TOOL_LIMIT_REACHED,
                                TOOL_LIMIT_REPLY,
                                loopResult,
                                null
                        );
                    }
                    return new AgentCallResult(reply, loopResult);
                } catch (AgentChatException exception) {
                    completed.set(true);
                    throw exception;
                } catch (RuntimeException exception) {
                    AgentLoopGuard.LoopResult loopResult = Thread.currentThread().isInterrupted()
                            ? agentLoopGuard.timeout()
                            : agentLoopGuard.end();
                    completed.set(true);
                    if (isToolFailure(exception)) {
                        throw new AgentChatException(
                                AgentFailureCode.AGENT_TOOL_ERROR,
                                TOOL_ERROR_REPLY,
                                loopResult,
                                exception
                        );
                    }
                    throw new AgentChatException(
                            AgentFailureCode.AGENT_MODEL_ERROR,
                            MODEL_ERROR_REPLY,
                            loopResult,
                            exception
                    );
                } finally {
                    if (!completed.get() && Thread.currentThread().isInterrupted()) {
                        agentLoopGuard.timeout();
                    }
                    agentLoopGuard.cleanup();
                }
            });
        } catch (RejectedExecutionException exception) {
            log.warn("Agent loop task rejected routePath={} model={} exceptionType={}",
                    routePath, model, exception.getClass().getSimpleName());
            log.debug("Agent loop task rejection detail", exception);
            return AgentCallOutcome.failure(
                    EXECUTOR_REJECTED_REPLY,
                    AgentFailureCode.AGENT_EXECUTOR_REJECTED,
                    null
            );
        }
        try {
            AgentCallResult result = future.get(properties.getAgentTimeout().toMillis(), TimeUnit.MILLISECONDS);
            log.info("Agent tool loop completed routePath={} model={} iterations={} toolCalls={} toolNames={} limitReached={}",
                    routePath, model, result.loopResult().iterations(), result.loopResult().toolCalls(),
                    result.loopResult().toolNames(), result.loopResult().limitReached());
            return AgentCallOutcome.success(result.reply(), result.loopResult());
        } catch (TimeoutException exception) {
            cancelled.set(true);
            future.cancel(true);
            log.warn("Agent tool loop timed out routePath={} model={} timeoutMs={}",
                    routePath, model, properties.getAgentTimeout().toMillis());
            return AgentCallOutcome.failure(TIMEOUT_REPLY, AgentFailureCode.AGENT_TIMEOUT, null);
        } catch (InterruptedException exception) {
            cancelled.set(true);
            future.cancel(true);
            Thread.currentThread().interrupt();
            return AgentCallOutcome.failure(TIMEOUT_REPLY, AgentFailureCode.AGENT_TIMEOUT, null);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(cause);
        }
    }

    private boolean isToolFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String className = current.getClass().getName();
            if (TOOL_EXECUTION_EXCEPTION_MODEL.equals(className)
                    || TOOL_EXECUTION_EXCEPTION_TOOL.equals(className)
                    || TOOL_EXECUTION_EXCEPTION_EXECUTION.equals(className)
                    || current instanceof IllegalArgumentException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void logAgentOutcome(
            String routePath,
            String model,
            String userHash,
            int inputLength,
            int historyMessageCount,
            AgentLoopGuard.LoopResult loopResult,
            AgentFailureCode failureCode,
            long elapsedMs
    ) {
        int toolLoopIterations = loopResult == null ? 0 : loopResult.iterations();
        int toolCallCount = loopResult == null ? 0 : loopResult.toolCalls();
        List<String> toolNames = loopResult == null ? List.of() : loopResult.toolNames();
        boolean limitReached = loopResult != null && loopResult.limitReached();
        log.info(
                "Agent chat request finished routePath={} model={} userHash={} inputLength={} historyMessageCount={} "
                        + "toolLoopIterations={} toolCallCount={} toolNames={} totalElapsedMs={} failureCode={} limitReached={}",
                routePath,
                model,
                userHash,
                inputLength,
                historyMessageCount,
                toolLoopIterations,
                toolCallCount,
                toolNames,
                elapsedMs,
                failureCode == null ? "none" : failureCode,
                limitReached
        );
    }

    private Map<String, Object> toolContext(String userId) {
        return StringUtils.hasText(userId) ? Map.of(USER_ID_CONTEXT_KEY, userId) : Map.of();
    }

    private record AgentCallOutcome(
            String reply,
            AgentFailureCode failureCode,
            AgentLoopGuard.LoopResult loopResult
    ) {

        private static AgentCallOutcome success(String reply, AgentLoopGuard.LoopResult loopResult) {
            return new AgentCallOutcome(reply, null, loopResult);
        }

        private static AgentCallOutcome failure(
                String reply,
                AgentFailureCode failureCode,
                AgentLoopGuard.LoopResult loopResult
        ) {
            return new AgentCallOutcome(reply, failureCode, loopResult);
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
