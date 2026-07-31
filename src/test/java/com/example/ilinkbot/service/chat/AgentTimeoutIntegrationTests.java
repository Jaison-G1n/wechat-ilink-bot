package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.AgentLoopConfiguration;
import com.example.ilinkbot.config.AgentLoopProperties;
import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

class AgentTimeoutIntegrationTests {

    @Test
    void modelTimeoutReturnsTimeoutReplyAndCleansState() throws Exception {
        LargeLanguageModelProperties properties = properties();
        properties.setAgentTimeout(Duration.ofMillis(100));
        AgentLoopGuard guard = new AgentLoopGuard(properties);
        ThreadPoolExecutor executor = executor(1, 4);
        ChatMessagePersistenceService persistence = persistence();
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(OpenAiChatOptions.builder().model("test-model").build());
        AtomicBoolean interrupted = new AtomicBoolean(false);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException exception) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
                throw new RuntimeException(exception);
            }
            return textResponse("late reply");
        });
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(ToolCallingAdvisor.builder()
                        .toolExecutionEligibilityChecker(guard)
                        .build())
                .build();

        AgentChatService service = new AgentChatService(
                chatClient,
                mock(ChatClient.class),
                properties,
                persistence,
                guard,
                executor
        );
        try {
            assertThat(service.chat("wx-user", "hello", null))
                    .isEqualTo(AgentChatService.TIMEOUT_REPLY);

            Future<Boolean> leakedState = executor.submit(() -> guard.apply(toolCallResponse()));
            assertThat(leakedState.get(5, TimeUnit.SECONDS)).isFalse();
            assertThat(interrupted.get()).isTrue();
            verify(persistence, never()).saveOutboundText(anyString(), anyString());
            verify(persistence, never()).saveFailedOutboundText(anyString(), anyString(), anyString());
        } finally {
            executor.shutdownNow();
        }
    }

    private static LargeLanguageModelProperties properties() {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setApiKey("test-key");
        properties.setModel("agent-model");
        properties.setPlainModel("plain-model");
        properties.setAgentTimeout(Duration.ofSeconds(5));
        return properties;
    }

    private static ChatMessagePersistenceService persistence() {
        ChatMessagePersistenceService persistence = mock(ChatMessagePersistenceService.class);
        when(persistence.findRecentTextConversation(anyString(), any(), anyInt())).thenReturn(List.of());
        return persistence;
    }

    private static ThreadPoolExecutor executor(int corePoolSize, int queueCapacity) {
        AgentLoopProperties loopProperties = new AgentLoopProperties();
        loopProperties.setCorePoolSize(corePoolSize);
        loopProperties.setMaxPoolSize(corePoolSize);
        loopProperties.setQueueCapacity(queueCapacity);
        return new AgentLoopConfiguration().agentLoopExecutor(loopProperties);
    }

    private static ChatResponse textResponse(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static ChatResponse toolCallResponse() {
        AssistantMessage.ToolCall call = new AssistantMessage.ToolCall(
                "id-1", "function", "weather_query", "{}"
        );
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                .toolCalls(List.of(call))
                .build())));
    }
}
