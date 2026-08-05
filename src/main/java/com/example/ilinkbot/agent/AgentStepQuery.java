package com.example.ilinkbot.agent;

import java.time.Instant;

public record AgentStepQuery(
        Long userId,
        Instant from,
        Instant to
) {
}
