package com.example.ilinkbot.service.voice.voiceswitch;

import com.example.ilinkbot.config.TextToSpeechProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 基于正则表达式的音色切换处理器（fallback 路径）。
 * 当 LLM 音色检测未命中时，使用正则匹配兜底。
 */
@Slf4j
@Component
public class VoiceSwitchHandler {

    private final VoiceSelector voiceSelector;
    private final TextToSpeechProperties ttsProperties;

    public VoiceSwitchHandler(VoiceSelector voiceSelector, TextToSpeechProperties ttsProperties) {
        this.voiceSelector = voiceSelector;
        this.ttsProperties = ttsProperties;
    }

    /**
     * Handle a potential voice switch request from the user using regex matching.
     *
     * @param text the user's message
     * @return VoiceSwitchResult indicating whether a switch was detected and handled
     */
    public VoiceSwitchResult handle(String text) {
        log.info("Voice switch fallback handler processing textLength={}", text == null ? 0 : text.length());

        if (text == null || text.isBlank()) {
            return VoiceSwitchResult.notSwitched();
        }

        VoiceSwitchDetector detector = new VoiceSwitchDetector();
        String keyword = detector.detectKeyword(text);
        VoiceStyle style = keyword != null ? VoiceStyle.matchKeyword(keyword) : null;
        if (style == null) {
            style = VoiceStyle.matchKeyword(text);
        }
        if (style == null) {
            log.info("No voice style detected via regex textLength={}", text.length());
            return VoiceSwitchResult.notSwitched();
        }

        String voiceId = voiceSelector.selectVoiceId(style);
        if (!StringUtils.hasText(voiceId)) {
            log.warn("No voice ID available for style={}", style);
            return VoiceSwitchResult.notSwitched();
        }

        String confirmationText = voiceSelector.buildConfirmationText(style);

        log.info("Voice switch fallback triggered style={} voiceId={}", style, voiceId);
        return VoiceSwitchResult.switched(null, voiceId, confirmationText);
    }
}