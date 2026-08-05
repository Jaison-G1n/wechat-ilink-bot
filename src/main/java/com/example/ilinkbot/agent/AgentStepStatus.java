package com.example.ilinkbot.agent;

public enum AgentStepStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CACHE_HIT,
    CANCELLED,
    EXPIRED
}
