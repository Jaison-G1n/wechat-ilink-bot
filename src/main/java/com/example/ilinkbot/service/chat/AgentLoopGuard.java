package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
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
        state.set(new LoopState(routePath, model));
    }

    public LoopResult end() {
        LoopState current = state.get();
        state.remove();
        return current == null ? new LoopResult(0, 0, false) : current.result();
    }

    @Override
    public Boolean apply(ChatResponse response) {
        if (response == null || !response.hasToolCalls()) {
            return false;
        }
        LoopState current = state.get();
        if (current == null) {
            current = new LoopState("TOOL_AGENT", "unknown");
            state.set(current);
        }
        current.rounds.incrementAndGet();
        List<String> names = response.getResult() == null || response.getResult().getOutput() == null
                ? List.of()
                : response.getResult().getOutput().getToolCalls().stream()
                        .map(AssistantMessage.ToolCall::name)
                        .toList();
        current.toolCalls.addAndGet(names.size());
        log.info("Agent tool loop iteration={} toolCount={} tools={} routePath={} model={}",
                current.rounds.get(), names.size(), names, current.routePath, current.model);
        if (current.rounds.get() >= Math.max(1, properties.getMaxToolIterations())) {
            current.limitReached = true;
            log.warn("Agent tool loop limit reached maxIterations={} routePath={} model={}",
                    properties.getMaxToolIterations(), current.routePath, current.model);
            return false;
        }
        return true;
    }

    public record LoopResult(int iterations, int toolCalls, boolean limitReached) {
    }

    private static final class LoopState {
        private final String routePath;
        private final String model;
        private final AtomicInteger rounds = new AtomicInteger();
        private final AtomicInteger toolCalls = new AtomicInteger();
        private volatile boolean limitReached;

        private LoopState(String routePath, String model) {
            this.routePath = routePath;
            this.model = model;
        }

        private LoopResult result() {
            return new LoopResult(rounds.get(), toolCalls.get(), limitReached);
        }
    }
}
