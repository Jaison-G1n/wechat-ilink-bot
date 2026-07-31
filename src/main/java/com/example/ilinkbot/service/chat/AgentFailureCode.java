package com.example.ilinkbot.service.chat;

public enum AgentFailureCode {
    AGENT_TIMEOUT,
    AGENT_TOOL_LIMIT_REACHED,
    AGENT_MODEL_ERROR,
    AGENT_TOOL_ERROR,
    AGENT_EMPTY_RESPONSE,
    AGENT_EXECUTOR_REJECTED
}
