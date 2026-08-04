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
        Instant now = clockProvider.now();
        Long databaseUserId = null;
        try {
            databaseUserId = botUserResolver.requireDatabaseUserId(userId);
        } catch (RuntimeException ignored) {
            // 未认证用户由旧路由处理
        }
        String conversationId = conversationIdResolver.resolve(CHANNEL_WECHAT, userId);
        return new RequestContext(
                userId,
                databaseUserId,
                conversationId,
                CHANNEL_WECHAT,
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
