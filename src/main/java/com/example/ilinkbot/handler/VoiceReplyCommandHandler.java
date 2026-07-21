package com.example.ilinkbot.handler;

import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.service.voice.VoiceReplyService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VoiceReplyCommandHandler {

    private final VoiceReplyService voiceReplyService;

    public String handle(VoiceReplyRequestContext requestContext) {
        return voiceReplyService.answerCurrent(requestContext);
    }

    public String readText(VoiceReplyRequestContext requestContext) {
        return voiceReplyService.readText(requestContext);
    }
}
