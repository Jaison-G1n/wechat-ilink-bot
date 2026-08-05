package com.example.ilinkbot.service.conversation;

import com.example.ilinkbot.service.voice.VoiceReplyService;
import com.example.ilinkbot.service.voice.VoiceReplyService.SubtitleVideoRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 字幕视频确认提案执行：委托 VoiceReplyService 复用现有提交逻辑。 */
@Component
@RequiredArgsConstructor
public class SubtitleVideoFollowUpHandler implements FollowUpActionHandler {

    public static final String TYPE = "SUBTITLE_VIDEO_CONFIRMATION";
    public static final String ACTION = "GENERATE_SUBTITLE_VIDEO";

    private final ObjectProvider<VoiceReplyService> voiceReplyServiceProvider;
    private final ObjectMapper objectMapper;

    @Override
    public String followUpType() {
        return TYPE;
    }

    @Override
    public String execute(String userId, String actionName, String payloadJson) {
        try {
            SubtitleVideoRequest request = objectMapper.readValue(payloadJson, SubtitleVideoRequest.class);
            return voiceReplyServiceProvider.getObject().submitSubtitleVideoFollowUp(userId, request);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("subtitle video follow-up payload invalid", exception);
        }
    }
}
