package com.example.ilinkbot.context;

import java.time.Instant;
import java.util.List;

/** 统一请求上下文。userId 必须来自可信用户上下文，模型不能生成、修改或覆盖。 */
public record RequestContext(
        String userId,
        Long resolvedDatabaseUserId,
        String conversationId,
        String channel,
        String botId,
        String locale,
        String timezone,
        String requestId,
        String traceId,
        String originalText,
        Instant receivedAt,
        boolean authenticated,
        List<String> roles,
        List<String> permissions,
        String currentSkillSessionId
) {
    public RequestContext {
        roles = roles == null ? List.of() : List.copyOf(roles);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }
}
