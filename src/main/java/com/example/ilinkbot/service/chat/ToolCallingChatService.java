package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.model.chat.ChatMessage;
import com.example.ilinkbot.model.chat.ChatRequest;
import com.example.ilinkbot.model.chat.ChatResponse;
import com.example.ilinkbot.model.chat.Choice;
import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.WeatherTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class ToolCallingChatService {

    private static final int MAX_HISTORY_MESSAGES = 20;

    private final LargeLanguageModelService largeLanguageModelService;
    private final LargeLanguageModelProperties properties;
    private final WeatherTool weatherTool;
    private final PantryTool pantryTool;
    private final ObjectMapper objectMapper;
    private final ChatMessagePersistenceService chatMessagePersistenceService;

    public String chat(String message) {
        return chat(null, message, null);
    }

    public String chat(String userId, String message, String currentExternalMessageId) {
        if (!StringUtils.hasText(message)) {
            return "我还没有收到有效内容";
        }

        long startedAt = System.nanoTime();
        String stage = "tool_selection";
        try {
            List<ChatMessage> conversationMessages = conversationMessages(
                    userId,
                    message,
                    currentExternalMessageId
            );
            log.info(
                    "Function calling model request started phase=tool_selection model={} availableTools=[{}] inputCodePointLength={} historyMessageCount={}",
                    properties.getModel(),
                    String.join(",", availableToolNames()),
                    codePointLength(message),
                    conversationMessages.size() - 2
            );
            ChatResponse firstResponse = largeLanguageModelService.complete(
                    firstRequest(conversationMessages),
                    properties.getTimeout(),
                    false
            );
            if (firstResponse == null) {
                log.warn(
                        "Function calling model response missing phase=tool_selection model={} elapsedMs={}",
                        properties.getModel(),
                        elapsedMillis(startedAt)
                );
                return LargeLanguageModelService.FALLBACK_REPLY;
            }

            Choice firstChoice = firstChoice(firstResponse);
            ChatMessage assistantMessage = firstChoice == null ? null : firstChoice.getMessage();
            if (assistantMessage == null || assistantMessage.getToolCalls() == null || assistantMessage.getToolCalls().isEmpty()) {
                String content = assistantMessage == null ? null : assistantMessage.getContent();
                log.info(
                        "Function calling model decision selected=false requestId={} elapsedMs={} outputCodePointLength={}",
                        requestId(firstResponse),
                        elapsedMillis(startedAt),
                        codePointLength(content)
                );
                return StringUtils.hasText(content) ? content : LargeLanguageModelService.FALLBACK_REPLY;
            }

            log.info(
                    "Function calling model decision selected=true requestId={} toolCallCount={} toolNames={} elapsedMs={}",
                    requestId(firstResponse),
                    assistantMessage.getToolCalls().size(),
                    toolNames(assistantMessage.getToolCalls()),
                    elapsedMillis(startedAt)
            );
            List<ChatMessage> messages = new ArrayList<>(conversationMessages);
            messages.add(assistantMessage);
            stage = "tool_execution";
            for (Map<String, Object> toolCall : assistantMessage.getToolCalls()) {
                String toolName = functionValue(toolCall, "name");
                String arguments = functionValue(toolCall, "arguments");
                String toolCallId = stringValue(toolCall.get("id"));
                long toolStartedAt = System.nanoTime();
                log.info(
                        "Function calling tool execution started tool={} callId={}",
                        safeLogValue(toolName),
                        safeLogValue(toolCallId)
                );
                String resultJson = executeTool(toolName, arguments, userId);
                log.info(
                        "Function calling tool execution completed tool={} callId={} elapsedMs={} resultLength={}",
                        safeLogValue(toolName),
                        safeLogValue(toolCallId),
                        elapsedMillis(toolStartedAt),
                        resultJson.length()
                );
                messages.add(ChatMessage.tool(toolCallId, resultJson));
            }

            stage = "final_response";
            log.info(
                    "Function calling model request started phase=final_response model={} messageCount={}",
                    properties.getModel(),
                    messages.size()
            );
            ChatResponse secondResponse = largeLanguageModelService.complete(
                    new ChatRequest(
                            properties.getModel(),
                            messages,
                            properties.getTemperature(),
                            null,
                            null
                    ),
                    properties.getTimeout(),
                    false
            );
            if (secondResponse == null) {
                log.warn(
                        "Function calling model response missing phase=final_response model={} totalElapsedMs={}",
                        properties.getModel(),
                        elapsedMillis(startedAt)
                );
                return LargeLanguageModelService.FALLBACK_REPLY;
            }
            String reply = extractContent(secondResponse);
            log.info(
                    "Function calling completed requestId={} outputCodePointLength={} totalElapsedMs={}",
                    requestId(secondResponse),
                    codePointLength(reply),
                    elapsedMillis(startedAt)
            );
            return StringUtils.hasText(reply) ? reply : LargeLanguageModelService.FALLBACK_REPLY;
        } catch (RuntimeException exception) {
            log.warn(
                    "Function calling failed stage={} model={} exceptionType={} totalElapsedMs={}",
                    stage,
                    properties.getModel(),
                    exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt)
            );
            log.debug("Function calling failure detail stage={}", stage, exception);
            return LargeLanguageModelService.FALLBACK_REPLY;
        }
    }

    private ChatRequest firstRequest(List<ChatMessage> messages) {
        return new ChatRequest(
                properties.getModel(),
                messages,
                properties.getTemperature(),
                null,
                null,
                toolDefinitions(),
                "auto",
                false
        );
    }

    private List<Map<String, Object>> toolDefinitions() {
        List<Map<String, Object>> definitions = new ArrayList<>(weatherTool.definitions());
        definitions.addAll(pantryTool.definitions());
        return List.copyOf(definitions);
    }

    private String executeTool(String toolName, String arguments, String userId) {
        if (weatherTool.supports(toolName)) {
            return weatherTool.execute(arguments);
        }
        if (pantryTool.supports(toolName)) {
            return pantryTool.execute(toolName, arguments, userId);
        }
        return unsupportedToolResult(toolName);
    }

    private List<String> availableToolNames() {
        return List.of(WeatherTool.NAME, PantryTool.GET_NAME, PantryTool.UPDATE_NAME);
    }

    private List<ChatMessage> conversationMessages(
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

        List<ChatMessage> messages = new ArrayList<>(history.size() + 2);
        messages.add(new ChatMessage("system", properties.getSystemPrompt()));
        history.stream()
                .map(this::toChatMessage)
                .forEach(messages::add);
        messages.add(new ChatMessage("user", currentMessage));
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

    private ChatMessage toChatMessage(ChatMessageRecord record) {
        String role = record.direction() == MessageDirection.INBOUND ? "user" : "assistant";
        return new ChatMessage(role, record.content());
    }

    private boolean isCurrentInboundMessage(ChatMessageRecord record, String currentMessage) {
        return record.direction() == MessageDirection.INBOUND
                && record.content().equals(currentMessage);
    }

    private Choice firstChoice(ChatResponse response) {
        if (response == null || response.getChoices() == null || response.getChoices().isEmpty()) {
            return null;
        }
        return response.getChoices().getFirst();
    }

    private String extractContent(ChatResponse response) {
        Choice choice = firstChoice(response);
        if (choice == null || choice.getMessage() == null) {
            return "";
        }
        return choice.getMessage().getContent();
    }

    @SuppressWarnings("unchecked")
    private String functionValue(Map<String, Object> toolCall, String key) {
        if (toolCall == null) {
            return "";
        }
        Object function = toolCall.get("function");
        if (!(function instanceof Map<?, ?> functionMap)) {
            return "";
        }
        Object value = ((Map<String, Object>) functionMap).get(key);
        return stringValue(value);
    }

    private String stringValue(Object value) {
        return value == null ? "" : value.toString();
    }

    private List<String> toolNames(List<Map<String, Object>> toolCalls) {
        return toolCalls.stream()
                .map(toolCall -> safeLogValue(functionValue(toolCall, "name")))
                .toList();
    }

    private String requestId(ChatResponse response) {
        return response != null && StringUtils.hasText(response.getId())
                ? safeLogValue(response.getId())
                : "unknown";
    }

    private String safeLogValue(String value) {
        if (!StringUtils.hasText(value)) {
            return "unknown";
        }
        String sanitized = value.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.substring(0, Math.min(sanitized.length(), 80));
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

    private String unsupportedToolResult(String toolName) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "success", false,
                    "errorCode", "UNKNOWN_TOOL",
                    "message", "unsupported tool: " + toolName
            ));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to serialize tool failure", exception);
        }
    }
}
