package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.enums.MessageStatus;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.model.chat.ChatMessage;
import com.example.ilinkbot.model.chat.ChatRequest;
import com.example.ilinkbot.model.chat.ChatResponse;
import com.example.ilinkbot.model.chat.Choice;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.WeatherTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class WeatherToolCallingChatServiceTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void registersWeatherAndPantryToolsAndDispatchesWeatherCall() {
        LargeLanguageModelService llm = mock(LargeLanguageModelService.class);
        WeatherTool weatherTool = weatherTool();
        PantryTool pantryTool = pantryTool();
        String arguments = "{\"location\":\"南京\",\"date\":\"2026-07-23\"}";
        when(weatherTool.execute(arguments)).thenReturn("{\"success\":true,\"location\":\"南京\"}");
        when(llm.complete(any(ChatRequest.class), any(Duration.class), eq(false)))
                .thenReturn(toolCallResponse(WeatherTool.NAME, arguments), chatResponse("南京明天天气晴。"));

        String reply = service(llm, weatherTool, pantryTool, mock(ChatMessagePersistenceService.class))
                .chat("user-1", "南京明天天气怎么样", "msg-1");

        assertThat(reply).isEqualTo("南京明天天气晴。");
        verify(weatherTool).execute(arguments);
        verify(pantryTool, never()).execute(anyString(), anyString(), anyString());
        ArgumentCaptor<ChatRequest> requests = ArgumentCaptor.forClass(ChatRequest.class);
        verify(llm, times(2)).complete(requests.capture(), any(Duration.class), eq(false));
        assertThat(toolNames(requests.getAllValues().getFirst().getTools()))
                .containsExactly(WeatherTool.NAME, PantryTool.GET_NAME, PantryTool.UPDATE_NAME);
        assertThat(requests.getAllValues().get(1).getMessages().getLast().getRole()).isEqualTo("tool");
    }

    @Test
    void normalChatDoesNotExecuteAnyTool() {
        LargeLanguageModelService llm = mock(LargeLanguageModelService.class);
        WeatherTool weatherTool = weatherTool();
        PantryTool pantryTool = pantryTool();
        when(llm.complete(any(ChatRequest.class), any(Duration.class), eq(false)))
                .thenReturn(chatResponse("你好。"));

        String reply = service(llm, weatherTool, pantryTool, mock(ChatMessagePersistenceService.class))
                .chat("user-1", "你好", "msg-1");

        assertThat(reply).isEqualTo("你好。");
        verify(weatherTool, never()).execute(anyString());
        verify(pantryTool, never()).execute(anyString(), anyString(), anyString());
    }

    @Test
    void weatherFollowUpIncludesConversationHistory(CapturedOutput output) {
        LargeLanguageModelService llm = mock(LargeLanguageModelService.class);
        ChatMessagePersistenceService history = mock(ChatMessagePersistenceService.class);
        when(history.findRecentTextConversation("user-sensitive-id", "msg-3", 20)).thenReturn(List.of(
                record(1, MessageDirection.INBOUND, "南京今天天气怎么样"),
                record(2, MessageDirection.OUTBOUND, "南京今天晴。")
        ));
        when(llm.complete(any(ChatRequest.class), any(Duration.class), eq(false)))
                .thenReturn(chatResponse("明天也会是晴天。"));

        service(llm, weatherTool(), pantryTool(), history)
                .chat("user-sensitive-id", "那明天呢", "msg-3");

        ArgumentCaptor<ChatRequest> request = ArgumentCaptor.forClass(ChatRequest.class);
        verify(llm).complete(request.capture(), any(Duration.class), eq(false));
        assertThat(request.getValue().getMessages())
                .extracting(ChatMessage::getContent)
                .containsSubsequence("南京今天天气怎么样", "南京今天晴。", "那明天呢");
        assertThat(output).doesNotContain("user-sensitive-id", "secret-test-key");
    }

    private ToolCallingChatService service(
            LargeLanguageModelService llm,
            WeatherTool weatherTool,
            PantryTool pantryTool,
            ChatMessagePersistenceService history
    ) {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setApiKey("fake-key");
        properties.setModel("qwen3.7-plus");
        properties.setSystemPrompt("Use tools when needed.");
        properties.setTimeout(Duration.ofSeconds(1));
        return new ToolCallingChatService(llm, properties, weatherTool, pantryTool, objectMapper, history);
    }

    private WeatherTool weatherTool() {
        WeatherTool tool = mock(WeatherTool.class);
        when(tool.definitions()).thenReturn(List.of(Map.of("type", "function", "function", Map.of(
                "name", WeatherTool.NAME,
                "parameters", Map.of("type", "object")
        ))));
        when(tool.supports(WeatherTool.NAME)).thenReturn(true);
        return tool;
    }

    private PantryTool pantryTool() {
        PantryTool tool = mock(PantryTool.class);
        when(tool.definitions()).thenReturn(new PantryTool(new PantryService(), objectMapper).definitions());
        when(tool.supports(PantryTool.GET_NAME)).thenReturn(true);
        when(tool.supports(PantryTool.UPDATE_NAME)).thenReturn(true);
        return tool;
    }

    private ChatMessageRecord record(long id, MessageDirection direction, String content) {
        return new ChatMessageRecord(
                id, 1, "msg-" + id, direction, ChatMessageType.TEXT, content,
                direction == MessageDirection.INBOUND ? MessageStatus.RECEIVED : MessageStatus.SENT,
                null,
                OffsetDateTime.now()
        );
    }

    private ChatResponse chatResponse(String content) {
        ChatMessage message = new ChatMessage("assistant", content);
        Choice choice = new Choice();
        choice.setMessage(message);
        ChatResponse response = new ChatResponse();
        response.setChoices(List.of(choice));
        return response;
    }

    private ChatResponse toolCallResponse(String name, String arguments) {
        ChatMessage message = new ChatMessage("assistant", null);
        message.setToolCalls(List.of(toolCall("call-1", name, arguments)));
        Choice choice = new Choice();
        choice.setMessage(message);
        ChatResponse response = new ChatResponse();
        response.setChoices(List.of(choice));
        return response;
    }

    private Map<String, Object> toolCall(String id, String name, String arguments) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("arguments", arguments);
        Map<String, Object> call = new LinkedHashMap<>();
        call.put("id", id);
        call.put("type", "function");
        call.put("function", function);
        return call;
    }

    @SuppressWarnings("unchecked")
    private List<String> toolNames(List<Map<String, Object>> definitions) {
        return definitions.stream()
                .map(definition -> (Map<String, Object>) definition.get("function"))
                .map(function -> function.get("name").toString())
                .toList();
    }
}
