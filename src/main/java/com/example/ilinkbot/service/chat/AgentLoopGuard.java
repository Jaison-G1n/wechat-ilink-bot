package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolExecutionEligibilityChecker;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AgentLoopGuard implements ToolExecutionEligibilityChecker {

    private final LargeLanguageModelProperties properties;
    private final ThreadLocal<LoopState> state = new ThreadLocal<>();

    public AgentLoopGuard(LargeLanguageModelProperties properties) {
        this.properties = properties;
    }

    public void begin(String routePath, String model) {
        LoopState previous = state.get();
        if (previous != null) {
            log.warn("Agent tool loop begun while previous loop still active routePath={} model={} previousIterations={}",
                    routePath, model, previous.iterations.get());
            state.remove();
        }
        state.set(new LoopState(routePath, model));
        log.info("Agent tool loop started routePath={} model={}", routePath, model);
    }

    public LoopResult end() {
        LoopState current = state.get();
        state.remove();
        if (current == null) {
            log.warn("Agent tool loop ended without begin() state");
            return LoopResult.empty();
        }
        current.finished = true;
        log.info("Agent tool loop ended routePath={} model={} iterations={} toolCalls={} toolNames={} limitReached={} timedOut={} durationMs={}",
                current.routePath, current.model, current.iterations.get(), current.toolCalls.get(),
                current.toolNames, current.limitReached, current.timedOut, current.durationMillis());
        return current.result();
    }

    public LoopResult timeout() {
        LoopState current = state.get();
        state.remove();
        if (current == null) {
            log.warn("Agent tool loop timed out without active state");
            return LoopResult.emptyTimedOut();
        }
        current.timedOut = true;
        current.finished = true;
        log.warn("Agent tool loop timed out routePath={} model={} iterations={} toolCalls={} limitReached={} durationMs={}",
                current.routePath, current.model, current.iterations.get(), current.toolCalls.get(),
                current.limitReached, current.durationMillis());
        return current.result();
    }

    void cleanup() {
        LoopState current = state.get();
        if (current != null) {
            log.warn("Agent tool loop state cleaned up without terminal end() routePath={} model={} iterations={}",
                    current.routePath, current.model, current.iterations.get());
        }
        state.remove();
    }

    @Override
    public Boolean apply(ChatResponse response) {
        if (response == null || !response.hasToolCalls()) {
            return false;
        }
        LoopState current = state.get();
        if (current == null) {
            log.error("Agent tool call attempted without begin() - tool execution blocked");
            return false;
        }
        if (current.finished) {
            log.warn("Agent tool call attempted after loop finished routePath={} model={} timedOut={}",
                    current.routePath, current.model, current.timedOut);
            return false;
        }
        current.iterations.incrementAndGet();
        List<String> names = extractToolNames(response);
        current.toolCalls.addAndGet(names.size());
        current.toolNames.addAll(names);
        log.info("Agent tool loop iteration routePath={} model={} iterations={} toolCalls={} toolNames={} limitReached={}",
                current.routePath, current.model, current.iterations.get(), current.toolCalls.get(),
                names, current.limitReached);
        if (current.iterations.get() > Math.max(1, properties.getMaxToolIterations())) {
            current.limitReached = true;
            log.warn("Agent tool loop limit reached maxIterations={} routePath={} model={}",
                    properties.getMaxToolIterations(), current.routePath, current.model);
            return false;
        }
        return true;
    }

    private List<String> extractToolNames(ChatResponse response) {
        if (response.getResult() == null || response.getResult().getOutput() == null) {
            return List.of();
        }
        return response.getResult().getOutput().getToolCalls().stream()
                .map(AssistantMessage.ToolCall::name)
                .toList();
    }

    public record LoopResult(
            int iterations,
            int toolCalls,
            boolean limitReached,
            boolean finished,
            boolean timedOut,
            List<String> toolNames
    ) {

        static LoopResult empty() {
            return new LoopResult(0, 0, false, false, false, List.of());
        }

        static LoopResult emptyTimedOut() {
            return new LoopResult(0, 0, false, false, true, List.of());
        }
    }

    private static final class LoopState {
        private final String routePath;
        private final String model;
        private final long startTimeNanos;
        private final AtomicInteger iterations = new AtomicInteger();
        private final AtomicInteger toolCalls = new AtomicInteger();
        private final List<String> toolNames = Collections.synchronizedList(new ArrayList<>());
        private volatile boolean limitReached;
        private volatile boolean finished;
        private volatile boolean timedOut;

        private LoopState(String routePath, String model) {
            this.routePath = routePath;
            this.model = model;
            this.startTimeNanos = System.nanoTime();
        }

        private long durationMillis() {
            return java.time.Duration.ofNanos(System.nanoTime() - startTimeNanos).toMillis();
        }

        private LoopResult result() {
            return new LoopResult(
                    iterations.get(),
                    toolCalls.get(),
                    limitReached,
                    finished,
                    timedOut,
                    List.copyOf(toolNames)
            );
        }
    }
}
