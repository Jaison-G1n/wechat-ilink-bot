package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.example.ilinkbot.config.AgentLoopConfiguration;
import com.example.ilinkbot.config.AgentLoopProperties;
import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;

class AgentChatServicePhase2Tests {

    private final List<ThreadPoolExecutor> executors = new ArrayList<>();

    @AfterEach
    void shutdownExecutors() {
        executors.forEach(ThreadPoolExecutor::shutdownNow);
        executors.clear();
    }

    @Test
    void plainChatUsesPlainClientAndSkipsAgentClient() {
        ChatClient plainChatClient = deepStubChatClient();
        ChatClient agentChatClient = deepStubChatClient();
        when(plainChatClient.prompt().messages(anyList()).call().content()).thenReturn("plain reply");
        AgentChatService service = service(agentChatClient, plainChatClient);

        String reply = service.chatPlain("wx-user", "hello", null);

        assertThat(reply).isEqualTo("plain reply");
        verify(agentChatClient, never()).prompt();
    }

    @Test
    void toolChatUsesAgentClient() {
        ChatClient agentChatClient = deepStubChatClient();
        ChatClient plainChatClient = deepStubChatClient();
        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenReturn("agent reply");
        AgentChatService service = service(agentChatClient, plainChatClient);

        String reply = service.chat("wx-user", "hello", null);

        assertThat(reply).isEqualTo("agent reply");
        verify(plainChatClient, never()).prompt();
    }

    @Test
    void modelExceptionReturnsSafeModelError() {
        ChatClient agentChatClient = deepStubChatClient();
        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenThrow(new RuntimeException("model boom"));
        AgentChatService service = service(agentChatClient, deepStubChatClient());

        assertThat(service.chat("wx-user", "hello", null))
                .isEqualTo(AgentChatService.MODEL_ERROR_REPLY);
    }

    @Test
    void toolExceptionReturnsSafeToolError() {
        ChatClient agentChatClient = deepStubChatClient();
        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenThrow(new IllegalArgumentException("tool boom"));
        AgentChatService service = service(agentChatClient, deepStubChatClient());

        assertThat(service.chat("wx-user", "hello", null))
                .isEqualTo(AgentChatService.TOOL_ERROR_REPLY);
    }

    @Test
    void emptyResponseReturnsSafeFallback() {
        ChatClient agentChatClient = deepStubChatClient();
        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenReturn("");
        AgentChatService service = service(agentChatClient, deepStubChatClient());

        assertThat(service.chat("wx-user", "hello", null))
                .isEqualTo(AgentChatService.EMPTY_RESPONSE_REPLY);
    }

    @Test
    void timeoutReturnsTimeoutPrompt() throws Exception {
        LargeLanguageModelProperties properties = properties();
        properties.setAgentTimeout(Duration.ofMillis(100));
        ThreadPoolExecutor executor = executor(1, 4);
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
                agentChatClient, deepStubChatClient(), properties, persistence, guard, executor);
        assertThat(service.chat("wx-user", "hello", null))
                .isEqualTo(AgentChatService.TIMEOUT_REPLY);
    }

    @Test
    void missingApiKeySkipsModelCall() {
        LargeLanguageModelProperties properties = properties();
        properties.setApiKey("");
        ChatClient agentChatClient = deepStubChatClient();
        ChatClient plainChatClient = deepStubChatClient();
        AgentChatService service = new AgentChatService(
                agentChatClient,
                plainChatClient,
                properties,
                persistence(),
                new AgentLoopGuard(properties),
                executor(1, 4)
        );

        String reply = service.chat("wx-user", "hello", null);

        assertThat(reply).isEqualTo(AgentChatService.API_KEY_MISSING_REPLY);
        verify(agentChatClient, never()).prompt();
        verify(plainChatClient, never()).prompt();
    }

    @Test
    void toolContextCarriesCurrentUserPerRequest() {
        ChatClient agentChatClient = deepStubChatClient();
        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenReturn("ok");
        AgentChatService service = service(agentChatClient, deepStubChatClient());

        service.chat("user-1", "hello", null);
        service.chat("user-2", "hello", null);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentChatClient.prompt().messages(anyList()), times(3)).toolContext(captor.capture());
        assertThat(captor.getAllValues().stream()
                .filter(context -> context != null && !context.isEmpty())
                .toList()).containsExactly(
                Map.of(AgentChatService.USER_ID_CONTEXT_KEY, "user-1"),
                Map.of(AgentChatService.USER_ID_CONTEXT_KEY, "user-2")
        );
    }

    @Test
    void failureDoesNotWriteAssistantHistory() {
        ChatClient agentChatClient = deepStubChatClient();
        when(agentChatClient.prompt().messages(anyList()).toolContext(anyMap()).call().content())
                .thenThrow(new RuntimeException("model boom"));
        ChatMessagePersistenceService persistence = persistence();
        AgentChatService service = new AgentChatService(
                agentChatClient,
                deepStubChatClient(),
                properties(),
                persistence,
                new AgentLoopGuard(properties()),
                executor(1, 4)
        );

        service.chat("wx-user", "hello", null);

        verify(persistence, never()).saveOutboundText(anyString(), anyString());
        verify(persistence, never()).saveFailedOutboundText(anyString(), anyString(), anyString());
    }

    private AgentChatService service(ChatClient agentChatClient, ChatClient plainChatClient) {
        LargeLanguageModelProperties properties = properties();
        return new AgentChatService(
                agentChatClient,
                plainChatClient,
                properties,
                persistence(),
                new AgentLoopGuard(properties),
                executor(1, 4)
        );
    }

    private ThreadPoolExecutor executor(int corePoolSize, int queueCapacity) {
        AgentLoopProperties loopProperties = new AgentLoopProperties();
        loopProperties.setCorePoolSize(corePoolSize);
        loopProperties.setMaxPoolSize(corePoolSize);
        loopProperties.setQueueCapacity(queueCapacity);
        ThreadPoolExecutor executor = new AgentLoopConfiguration().agentLoopExecutor(loopProperties);
        executors.add(executor);
        return executor;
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
}
