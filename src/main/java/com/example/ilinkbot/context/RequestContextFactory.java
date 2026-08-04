package com.example.ilinkbot.context;

import com.example.ilinkbot.service.user.BotUserResolver;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 微信/测试入口统一转换为 RequestContext；userId 来自可信用户上下文。 */
@Component
@RequiredArgsConstructor
public class RequestContextFactory {

    public static final String CHANNEL_WECHAT = "WECHAT";

    private final ConversationIdResolver conversationIdResolver;
    private final BotUserResolver botUserResolver;
    private final ClockProvider clockProvider;

    public RequestContext create(String userId, String text, String contextToken, String inboundMessageId) {
        return create(userId, text, contextToken, inboundMessageId, CHANNEL_WECHAT);
    }

    /** HTTP 入口：channel=HTTP，conversationId 仍由 ConversationIdResolver 生成。 */
    public RequestContext createHttp(String authenticatedUserId, String text) {
        return create(authenticatedUserId, text, null, null, "HTTP");
    }

    private RequestContext create(String userId, String text, String contextToken, String inboundMessageId,
            String channel) {
        Instant now = clockProvider.now();
        Long databaseUserId = null;
        try {
            databaseUserId = botUserResolver.requireDatabaseUserId(userId);
        } catch (RuntimeException ignored) {
            // 未认证用户由旧路由处理
        }
        String conversationId = conversationIdResolver.resolve(channel, userId);
        return new RequestContext(
                userId,
                databaseUserId,
                conversationId,
                channel,
                conversationIdResolver.botId(),
                "zh-CN",
                "Asia/Shanghai",
                "req-" + UUID.randomUUID(),
                "trc-" + UUID.randomUUID(),
                text,
                now,
                true,
                List.of("USER"),
                List.of(),
                null
        );
    }
}
