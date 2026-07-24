package com.example.ilinkbot.service.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class ToolExecutionRecorder {

    private final ThreadLocal<List<String>> calls = ThreadLocal.withInitial(ArrayList::new);
    private final ThreadLocal<Map<String, Long>> startTimes = ThreadLocal.withInitial(java.util.HashMap::new);

    public void recordStart(String toolName) {
        calls.get().add(toolName);
        startTimes.get().put(toolName, System.currentTimeMillis());
    }

    public void recordEnd(String toolName, long elapsedMs) {
        startTimes.get().remove(toolName);
    }

    /** @deprecated Use recordStart/recordEnd instead */
    @Deprecated
    public void record(String toolName) {
        calls.get().add(toolName);
    }

    public List<String> getCalls() {
        return new ArrayList<>(calls.get());
    }

    public void clear() {
        calls.get().clear();
    }
}
