package com.example.ilinkbot.model.publish;
import java.time.OffsetDateTime;
public record PublishSessionCreatedResponse(String token, OffsetDateTime expiresAt) { }
