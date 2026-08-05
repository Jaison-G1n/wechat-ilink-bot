package com.example.ilinkbot.service.conversation;

import com.example.ilinkbot.handler.ImageMessageHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 图片发现提案执行：委托 ImageMessageHandler 复用视觉分析逻辑。 */
@Component
@RequiredArgsConstructor
public class ImageDiscoveryFollowUpHandler implements FollowUpActionHandler {

    public static final String TYPE = "IMAGE_DISCOVERY";

    private final ObjectProvider<ImageMessageHandler> imageMessageHandlerProvider;

    @Override
    public String followUpType() {
        return TYPE;
    }

    @Override
    public String execute(String userId, String actionName, String payloadJson) {
        return imageMessageHandlerProvider.getObject()
                .executeStoredImageFollowUp(userId, actionName, payloadJson);
    }
}
