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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ToolCallingChatServiceTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void normalChatReturnsModelContentWithoutExecutingPantryTool() {
        LargeLanguageModelService llm = mock(LargeLanguageModelService.class);
        PantryTool pantryTool = pantryTool();
        when(llm.complete(any(ChatRequest.class), any(Duration.class), eq(false)))
                .thenReturn(chatResponse("你好呀"));

        String reply = service(llm, pantryTool).chat("你好");

        assertThat(reply).isEqualTo("你好呀");
        verify(pantryTool, never()).execute(anyString(), anyString(), anyString());
    }

    @Test
    void pantryToolCallReturnsFinalModelContentAndPreservesToolProtocol() {
        LargeLanguageModelService llm = mock(LargeLanguageModelService.class);
        PantryTool pantryTool = pantryTool();
        when(pantryTool.execute(PantryTool.GET_NAME, "{}", "user-1"))
                .thenReturn("{\"success\":true,\"items\":[]}");
        when(llm.complete(any(ChatRequest.class), any(Duration.class), eq(false)))
                .thenReturn(toolCallResponse(PantryTool.GET_NAME, "{}"), chatResponse("冰箱目前是空的。"));

        String reply = service(llm, pantryTool).chat("user-1", "冰箱里有什么", "msg-1");

        assertThat(reply).isEqualTo("冰箱目前是空的。");
        verify(pantryTool).execute(PantryTool.GET_NAME, "{}", "user-1");
        ArgumentCaptor<ChatRequest> requests = ArgumentCaptor.forClass(ChatRequest.class);
        verify(llm, times(2)).complete(requests.capture(), any(Duration.class), eq(false));
        assertThat(toolNames(requests.getAllValues().getFirst().getTools()))
                .containsExactly(PantryTool.GET_NAME, PantryTool.UPDATE_NAME);
        assertThat(requests.getAllValues().get(1).getMessages().getLast().getRole()).isEqualTo("tool");
    }

    @Test
    void unsupportedToolProducesStructuredFailureForFinalModelRequest() {
        LargeLanguageModelService llm = mock(LargeLanguageModelService.class);
        when(llm.complete(any(ChatRequest.class), any(Duration.class), eq(false)))
                .thenReturn(toolCallResponse("search_web", "{}"), chatResponse("暂不支持该工具。"));

        String reply = service(llm, pantryTool()).chat("搜索一下");

        assertThat(reply).isEqualTo("暂不支持该工具。");
        ArgumentCaptor<ChatRequest> requests = ArgumentCaptor.forClass(ChatRequest.class);
        verify(llm, times(2)).complete(requests.capture(), any(Duration.class), eq(false));
        assertThat(requests.getAllValues().get(1).getMessages().getLast().getContent())
                .contains("UNKNOWN_TOOL", "search_web");
    }

    private ToolCallingChatService service(LargeLanguageModelService llm, PantryTool pantryTool) {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setApiKey("fake-key");
        properties.setModel("qwen3.7-plus");
        properties.setSystemPrompt("You are the normal chat assistant.");
        properties.setTimeout(Duration.ofSeconds(1));
        return new ToolCallingChatService(
                llm,
                properties,
                weatherTool(),
                pantryTool,
                objectMapper,
                mock(ChatMessagePersistenceService.class)
        );
    }

    private WeatherTool weatherTool() {
        WeatherTool weatherTool = mock(WeatherTool.class);
        when(weatherTool.definitions()).thenReturn(List.of());
        return weatherTool;
    }

    private PantryTool pantryTool() {
        PantryTool pantryTool = mock(PantryTool.class);
        when(pantryTool.definitions()).thenReturn(new PantryTool(new PantryService(), objectMapper).definitions());
        when(pantryTool.supports(PantryTool.GET_NAME)).thenReturn(true);
        when(pantryTool.supports(PantryTool.UPDATE_NAME)).thenReturn(true);
        return pantryTool;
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
