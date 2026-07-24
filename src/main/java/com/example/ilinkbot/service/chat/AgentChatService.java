package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentChatService {

    static final String USER_ID_CONTEXT_KEY = "userId";

    private static final int MAX_HISTORY_MESSAGES = 20;
    private static final String EMPTY_MESSAGE_REPLY = "我还没有收到有效内容";

    private final ChatClient agentChatClient;
    private final LargeLanguageModelProperties properties;
    private final ChatMessagePersistenceService chatMessagePersistenceService;

    public String chat(String userId, String message, String currentExternalMessageId) {
        if (!StringUtils.hasText(message)) {
            return EMPTY_MESSAGE_REPLY;
        }
        if (!StringUtils.hasText(properties.getApiKey())) {
            log.error("Agent chat model API key is not configured");
            return LargeLanguageModelService.FALLBACK_REPLY;
        }

        log.info("Agent request start userHash={} textLength={}", mask(userId), message.length());
        long startedAt = System.nanoTime();
        try {
            List<Message> messages = conversationMessages(userId, message, currentExternalMessageId);
            Map<String, Object> toolContext = StringUtils.hasText(userId)
                    ? Map.of(USER_ID_CONTEXT_KEY, userId)
                    : Map.of();
            log.info(
                    "Spring AI agent request started model={} inputCodePointLength={} historyMessageCount={}",
                    properties.getModel(),
                    codePointLength(message),
                    messages.size() - 1
            );

            String reply = agentChatClient.prompt()
                    .messages(messages)
                    .toolContext(toolContext)
                    .call()
                    .content();

            log.info(
                    "Spring AI agent request completed model={} outputCodePointLength={} elapsedMs={}",
                    properties.getModel(),
                    codePointLength(reply),
                    elapsedMillis(startedAt)
            );
      log.info("Agent response completed userHash={} replyLength={}", mask(userId), reply == null ? 0 : reply.length());
            return StringUtils.hasText(reply) ? reply : LargeLanguageModelService.FALLBACK_REPLY;
        } catch (RuntimeException exception) {
            log.warn(
                    "Spring AI agent request failed model={} exceptionType={} elapsedMs={}",
                    properties.getModel(),
                    exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt)
            );
            log.debug("Spring AI agent request failure detail", exception);
            return LargeLanguageModelService.FALLBACK_REPLY;
        }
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
        return Integer.toHexString(userId.hashCode());
    }

}
