package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.AgentLoopConfiguration;
import com.example.ilinkbot.config.AgentLoopProperties;
import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

class AgentChatServiceTests {

    @Test
    void timeoutReturnsFallbackAndCleansWorkerState() throws Exception {
        ThreadPoolExecutor executor = executor(1, 4);
        LargeLanguageModelProperties properties = properties();
        properties.setAgentTimeout(Duration.ofMillis(100));
        ChatMessagePersistenceService persistence = persistence();
        AgentLoopGuard guard = new AgentLoopGuard(properties);
        ChatClient agentChatClient = deepStubChatClient();

        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenAnswer(invocation -> {
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(exception);
                    }
                    return "late reply";
                });

        AgentChatService service = new AgentChatService(
                agentChatClient, mock(ChatClient.class), properties, persistence, guard, executor);
        try {
            assertThat(service.chat("wx-user", "hello", null))
                    .isEqualTo(AgentChatService.TIMEOUT_REPLY);

            Future<Boolean> leakedState = executor.submit(() -> guard.apply(toolResponse()));
            assertThat(leakedState.get(5, TimeUnit.SECONDS)).isFalse();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rejectedTaskReturnsFallbackWhenQueueIsFull() throws Exception {
        ThreadPoolExecutor executor = executor(1, 1);
        LargeLanguageModelProperties properties = properties();
        properties.setAgentTimeout(Duration.ofSeconds(5));
        ChatMessagePersistenceService persistence = persistence();
        AgentLoopGuard guard = new AgentLoopGuard(properties);
        ChatClient agentChatClient = deepStubChatClient();

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        executor.submit(() -> {
            started.countDown();
            await(release);
        });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        executor.submit(() -> { });

        AgentChatService service = new AgentChatService(
                agentChatClient, mock(ChatClient.class), properties, persistence, guard, executor);
        try {
            assertThat(service.chat("wx-user", "hello", null))
                    .isEqualTo(AgentChatService.EXECUTOR_REJECTED_REPLY);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private ThreadPoolExecutor executor(int corePoolSize, int queueCapacity) {
        AgentLoopProperties loopProperties = new AgentLoopProperties();
        loopProperties.setCorePoolSize(corePoolSize);
        loopProperties.setMaxPoolSize(corePoolSize);
        loopProperties.setQueueCapacity(queueCapacity);
        return new AgentLoopConfiguration().agentLoopExecutor(loopProperties);
    }

    private LargeLanguageModelProperties properties() {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setApiKey("test-key");
        properties.setModel("agent-model");
        properties.setPlainModel("plain-model");
        return properties;
    }

    private ChatMessagePersistenceService persistence() {
        ChatMessagePersistenceService persistence = mock(ChatMessagePersistenceService.class);
        when(persistence.findRecentTextConversation(anyString(), any(), anyInt())).thenReturn(List.of());
        return persistence;
    }

    private ChatClient deepStubChatClient() {
        return mock(ChatClient.class, withSettings().defaultAnswer(Answers.RETURNS_DEEP_STUBS));
    }

    private ChatResponse toolResponse() {
        AssistantMessage.ToolCall call = new AssistantMessage.ToolCall("id", "function", "weather_query", "{}");
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                .toolCalls(List.of(call))
                .build())));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
