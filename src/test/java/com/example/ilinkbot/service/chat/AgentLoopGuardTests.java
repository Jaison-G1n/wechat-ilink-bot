package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

class AgentLoopGuardTests {

    @Test
    void stopsAfterConfiguredToolIterations() {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setMaxToolIterations(2);
        AgentLoopGuard guard = new AgentLoopGuard(properties);
        ChatResponse response = new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                .toolCalls(List.of(new AssistantMessage.ToolCall("id", "function", "weather_query", "{}")))
                .build())));

        guard.begin("TOOL_AGENT", "test-model");
        assertThat(guard.apply(response)).isTrue();
        assertThat(guard.apply(response)).isFalse();
        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(2);
            assertThat(result.toolCalls()).isEqualTo(2);
            assertThat(result.limitReached()).isTrue();
        });
    }
}
