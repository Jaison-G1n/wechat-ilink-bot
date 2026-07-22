package com.example.ilinkbot.model.chat;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatRequest {

    private String model;

    private List<ChatMessage> messages;

    private Double temperature;

    @JsonProperty("max_tokens")
    private Integer maxTokens;

    @JsonProperty("enable_thinking")
    private Boolean enableThinking;

    private List<Map<String, Object>> tools;

    @JsonProperty("tool_choice")
    private String toolChoice;

    @JsonProperty("parallel_tool_calls")
    private Boolean parallelToolCalls;

    public ChatRequest(String model, List<ChatMessage> messages, Double temperature) {
        this(model, messages, temperature, null);
    }

    public ChatRequest(String model, List<ChatMessage> messages, Double temperature, Integer maxTokens) {
        this(model, messages, temperature, maxTokens, null);
    }

    public ChatRequest(
            String model,
            List<ChatMessage> messages,
            Double temperature,
            Integer maxTokens,
            Boolean enableThinking
    ) {
        this(model, messages, temperature, maxTokens, enableThinking, null, null, null);
    }

    public ChatRequest(
            String model,
            List<ChatMessage> messages,
            Double temperature,
            Integer maxTokens,
            Boolean enableThinking,
            List<Map<String, Object>> tools,
            String toolChoice,
            Boolean parallelToolCalls
    ) {
        this.model = model;
        this.messages = messages;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.enableThinking = enableThinking;
        this.tools = tools;
        this.toolChoice = toolChoice;
        this.parallelToolCalls = parallelToolCalls;
    }
}
