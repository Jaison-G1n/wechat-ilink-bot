package com.example.ilinkbot.intent;

import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class VoiceReplyIntentDetector {

    private static final List<String> READ_LAST_PHRASES = List.of(
            "把刚才的回答读给我听",
            "读一下上一条回答",
            "把上一条回答转成语音",
            "把刚才的回复读给我听",
            "读一下刚才的回答"
    );

    private static final List<String> PREFIXES = List.of(
            "用语音回答：",
            "用语音回答:",
            "请用语音回答",
            "语音回复：",
            "语音回复:",
            "用语音回复我",
            "用语音回复",
            "语音回复我",
            "用语音回答我",
            "用语音告诉我",
            "用声音回答"
    );

    private static final List<String> READ_TEXT_PREFIXES = List.of(
            "给我朗读一下",
            "帮我朗读一下",
            "请帮我朗读一下",
            "麻烦朗读一下",
            "朗读一下",
            "请朗读",
            "给我朗读",
            "帮我朗读",
            "朗读：",
            "朗读:",
            "朗读",
            "请读一下",
            "给我读一下",
            "帮我读一下",
            "读一下",
            "读一读",
            "请念一下",
            "给我念一下",
            "帮我念一下",
            "念一下"
    );

    private static final List<String> READ_TEXT_SUFFIXES = List.of(
            "，并用语音回复给我",
            "并用语音回复给我",
            "，用语音回复给我",
            "用语音回复给我",
            "，语音回复给我",
            "语音回复给我",
            "，并用语音回复",
            "并用语音回复",
            "，用语音回复",
            "用语音回复",
            "，用语音发给我",
            "用语音发给我"
    );

    private static final List<String> NON_TTS_EXPLANATION_TERMS = List.of(
            "语音识别",
            "SILK语音格式",
            "silk语音格式",
            "微信语音怎么实现",
            "怎么分析一段语音",
            "qwen3-tts是什么",
            "TTS是什么",
            "tts是什么"
    );

    private static final List<String> SUBTITLE_VIDEO_SUFFIXES = List.of(
            "并帮我生成一个带字幕的视频",
            "同时帮我生成一个带字幕的视频",
            "然后帮我生成一个带字幕的视频",
            "并生成一个带字幕的视频",
            "同时生成一个带字幕的视频",
            "然后生成一个带字幕的视频",
            "再帮我生成带字幕的视频",
            "并帮我生成带字幕的视频",
            "同时帮我生成带字幕的视频",
            "并生成带字幕的视频",
            "同时生成带字幕的视频",
            "然后生成带字幕的视频",
            "并生成视频字幕",
            "同时生成视频字幕",
            "然后生成视频字幕",
            "再生成视频字幕",
            "并生成字幕视频",
            "同时生成字幕视频",
            "然后生成字幕视频",
            "再生成字幕视频"
    );

    public VoiceReplyIntent detect(String text) {
        if (!StringUtils.hasText(text)) {
            return VoiceReplyIntent.none();
        }

        String trimmed = text.trim();
        if (isExplanationQuestion(trimmed)) {
            return VoiceReplyIntent.none();
        }

        if (READ_LAST_PHRASES.stream().anyMatch(trimmed::contains)) {
            return VoiceReplyIntent.readLastReply();
        }

        VoiceReplyIntent readTextIntent = detectReadText(trimmed);
        if (readTextIntent.voiceRequested()) {
            return readTextIntent;
        }

        for (String prefix : PREFIXES) {
            if (trimmed.startsWith(prefix)) {
                ParsedVoiceRequest request = parseSubtitleVideoRequest(cleanedAfterPrefix(trimmed, prefix));
                return VoiceReplyIntent.answerCurrent(request.text(), request.subtitleVideoRequested());
            }
        }

        return VoiceReplyIntent.none();
    }

    private boolean isExplanationQuestion(String text) {
        return NON_TTS_EXPLANATION_TERMS.stream().anyMatch(text::contains);
    }

    private String cleanedAfterPrefix(String text, String prefix) {
        return text.substring(prefix.length()).trim();
    }

    private VoiceReplyIntent detectReadText(String text) {
        for (String prefix : READ_TEXT_PREFIXES) {
            if (!text.startsWith(prefix)) {
                continue;
            }
            String content = cleanedAfterPrefix(text, prefix);
            content = removeReadTextSuffix(content);
            ParsedVoiceRequest request = parseSubtitleVideoRequest(content);
            if (StringUtils.hasText(request.text())) {
                return VoiceReplyIntent.readText(request.text(), request.subtitleVideoRequested());
            }
        }
        return VoiceReplyIntent.none();
    }

    private String removeReadTextSuffix(String content) {
        String result = content.trim();
        boolean changed;
        do {
            changed = false;
            for (String suffix : READ_TEXT_SUFFIXES) {
                if (result.endsWith(suffix)) {
                    result = result.substring(0, result.length() - suffix.length()).trim();
                    changed = true;
                    break;
                }
            }
        } while (changed);
        return trimWrappingPunctuation(result);
    }

    private String trimWrappingPunctuation(String text) {
        return text.replaceAll("^[\\s，。！？；：、,.!?;:]+", "")
                .replaceAll("[\\s，。！？；：、,.!?;:]+$", "")
                .trim();
    }

    private ParsedVoiceRequest parseSubtitleVideoRequest(String text) {
        String trimmed = text.trim();
        for (String suffix : SUBTITLE_VIDEO_SUFFIXES) {
            if (trimmed.endsWith(suffix)) {
                String question = trimmed.substring(0, trimmed.length() - suffix.length());
                return new ParsedVoiceRequest(trimWrappingPunctuation(question), true);
            }
        }
        return new ParsedVoiceRequest(trimmed, false);
    }

    private record ParsedVoiceRequest(String text, boolean subtitleVideoRequested) {
    }
}
