package com.example.ilinkbot.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.stereotype.Component;

/** 参数规范化：固定 JSON 排序、统一日期格式、过滤 ToolContext 等非业务参数。 */
@Component
public class ToolArgumentCanonicalizer {

    private final ObjectMapper objectMapper;

    public ToolArgumentCanonicalizer() {
        this.objectMapper = new ObjectMapper();
    }

    public String canonicalize(Object[] args) {
        if (args == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (Object arg : args) {
            if (arg instanceof ToolContext) {
                continue;
            }
            parts.add(canonicalJson(arg));
        }
        return String.join("|", parts);
    }

    public String canonicalJson(Object value) {
        Object normalized = value instanceof Map<?, ?> map ? new TreeMap<>(map) : value;
        try {
            return objectMapper.writeValueAsString(normalized);
        } catch (Exception exception) {
            return String.valueOf(value);
        }
    }
}
