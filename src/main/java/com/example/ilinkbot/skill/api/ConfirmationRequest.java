package com.example.ilinkbot.skill.api;

import java.time.Instant;

/** 服务端创建的确认请求。Token 只在服务端内部使用，不展示给用户。 */
public record ConfirmationRequest(
        String confirmationId,
        String actionCode,
        String userMessage,
        Instant expiresAt
) {
}
