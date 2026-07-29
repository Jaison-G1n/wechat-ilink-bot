package com.example.ilinkbot.router;

import com.example.ilinkbot.service.chat.AgentChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Keeps WeChat text handling independent from former health-domain workflows.
 * Tech-digest commands will be routed here as dedicated services are introduced.
 */
@Component
@RequiredArgsConstructor
public class TextMessageRouter {

    private final AgentChatService agentChatService;

    public TextRouteResult route(String userId, String text) {
        return route(userId, text, null, null);
    }

    public TextRouteResult route(String userId, String text, String contextToken, String inboundMessageId) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(text)) {
            return TextRouteResult.ignored();
        }
        return TextRouteResult.handled(agentChatService.chatPlain(userId, text, inboundMessageId));
    }
}
