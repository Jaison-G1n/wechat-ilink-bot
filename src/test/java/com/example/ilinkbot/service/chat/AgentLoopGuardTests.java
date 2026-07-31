package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

class AgentLoopGuardTests {

    @Test
    void stopsAfterConfiguredToolIterations() {
        AgentLoopGuard guard = guardWithMaxIterations(2);

        guard.begin("TOOL_AGENT", "test-model");
        assertThat(guard.apply(toolResponse("weather_query"))).isTrue();
        assertThat(guard.apply(toolResponse("weather_query"))).isTrue();
        assertThat(guard.apply(toolResponse("weather_query"))).isFalse();
        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(3);
            assertThat(result.toolCalls()).isEqualTo(3);
            assertThat(result.limitReached()).isTrue();
            assertThat(result.finished()).isTrue();
            assertThat(result.timedOut()).isFalse();
        });
    }

    @Test
    void countsAllToolCallsAcrossIterations() {
        AgentLoopGuard guard = guardWithMaxIterations(10);

        guard.begin("TOOL_AGENT", "test-model");
        assertThat(guard.apply(toolResponse("weather_query", "date_query"))).isTrue();
        assertThat(guard.apply(toolResponse("pantry_query"))).isTrue();
        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(2);
            assertThat(result.toolCalls()).isEqualTo(3);
            assertThat(result.limitReached()).isFalse();
            assertThat(result.finished()).isTrue();
            assertThat(result.timedOut()).isFalse();
        });
    }

    @Test
    void endClearsStateAndBlocksLaterToolCalls() {
        AgentLoopGuard guard = guardWithMaxIterations(10);

        guard.begin("TOOL_AGENT", "test-model");
        assertThat(guard.apply(toolResponse("weather_query"))).isTrue();
        assertThat(guard.end().finished()).isTrue();

        assertThat(guard.apply(toolResponse("weather_query"))).isFalse();
        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isZero();
            assertThat(result.finished()).isFalse();
            assertThat(result.timedOut()).isFalse();
        });
    }

    @Test
    void timeoutMarksStateAndClearsThreadLocal() {
        AgentLoopGuard guard = guardWithMaxIterations(10);

        guard.begin("TOOL_AGENT", "test-model");
        assertThat(guard.apply(toolResponse("weather_query"))).isTrue();
        assertThat(guard.timeout()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(1);
            assertThat(result.toolCalls()).isEqualTo(1);
            assertThat(result.finished()).isTrue();
            assertThat(result.timedOut()).isTrue();
        });

        assertThat(guard.apply(toolResponse("weather_query"))).isFalse();
        assertThat(guard.end().timedOut()).isFalse();
    }

    @Test
    void applyWithoutBeginBlocksToolExecution() {
        AgentLoopGuard guard = guardWithMaxIterations(10);

        assertThat(guard.apply(toolResponse("weather_query"))).isFalse();
    }

    @Test
    void threadLocalStateIsIsolatedAcrossThreads() throws Exception {
        AgentLoopGuard guard = guardWithMaxIterations(10);
        guard.begin("TOOL_AGENT", "main-model");
        assertThat(guard.apply(toolResponse("main_tool"))).isTrue();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<AgentLoopGuard.LoopResult> workerResult = executor.submit(() -> {
                guard.begin("TOOL_AGENT", "worker-model");
                guard.apply(toolResponse("worker_tool"));
                return guard.end();
            });
            assertThat(workerResult.get(5, TimeUnit.SECONDS)).satisfies(result -> {
                assertThat(result.iterations()).isEqualTo(1);
                assertThat(result.toolCalls()).isEqualTo(1);
                assertThat(result.finished()).isTrue();
                assertThat(result.timedOut()).isFalse();
            });
        } finally {
            executor.shutdownNow();
        }

        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(1);
            assertThat(result.toolCalls()).isEqualTo(1);
            assertThat(result.finished()).isTrue();
            assertThat(result.timedOut()).isFalse();
        });
    }

    @Test
    void beginAfterTimeoutStartsCleanLoop() {
        AgentLoopGuard guard = guardWithMaxIterations(10);

        guard.begin("TOOL_AGENT", "first-model");
        guard.timeout();

        guard.begin("TOOL_AGENT", "second-model");
        assertThat(guard.apply(toolResponse("weather_query"))).isTrue();
        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(1);
            assertThat(result.toolCalls()).isEqualTo(1);
            assertThat(result.timedOut()).isFalse();
        });
    }

    @Test
    void beginReplacesLeakedActiveState() {
        AgentLoopGuard guard = guardWithMaxIterations(10);

        guard.begin("TOOL_AGENT", "first-model");
        guard.apply(toolResponse("first_tool"));
        guard.begin("TOOL_AGENT", "second-model");

        assertThat(guard.apply(toolResponse("second_tool"))).isTrue();
        assertThat(guard.end()).satisfies(result -> {
            assertThat(result.iterations()).isEqualTo(1);
            assertThat(result.toolCalls()).isEqualTo(1);
            assertThat(result.finished()).isTrue();
        });
    }

    private AgentLoopGuard guardWithMaxIterations(int maxIterations) {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setMaxToolIterations(maxIterations);
        return new AgentLoopGuard(properties);
    }

    private ChatResponse toolResponse(String... toolNames) {
        List<AssistantMessage.ToolCall> calls = Arrays.stream(toolNames)
                .map(name -> new AssistantMessage.ToolCall("id-" + name, "function", name, "{}"))
                .toList();
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                .toolCalls(calls)
                .build())));
    }
}
