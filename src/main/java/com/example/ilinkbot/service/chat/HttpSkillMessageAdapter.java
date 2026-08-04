package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.context.RequestContextFactory;
import com.example.ilinkbot.routing.SkillMessagePipeline;
import com.example.ilinkbot.router.TextRouteResult;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * HTTP 消息入口适配器：复用 RequestContextFactory（channel=HTTP）与 SkillMessagePipeline。
 * 只接收服务端可信的认证用户标识，请求体无法覆盖 userId；写操作确认由管线内 Skill 保证。
 */
@Service
@RequiredArgsConstructor
public class HttpSkillMessageAdapter {

    private final RequestContextFactory requestContextFactory;
    private final ObjectProvider<SkillMessagePipeline> pipelineProvider;

    public Optional<String> route(String authenticatedUserId, String text) {
        SkillMessagePipeline pipeline = pipelineProvider.getIfAvailable();
        if (pipeline == null) {
            return Optional.empty();
        }
        RequestContext context = requestContextFactory.createHttp(authenticatedUserId, text);
        if (context.resolvedDatabaseUserId() == null) {
            return Optional.empty();
        }
        return pipeline.route(context, text)
                .map(TextRouteResult::reply);
    }
}
