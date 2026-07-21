package com.example.ilinkbot.service.voice;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.TextToSpeechProperties;
import org.junit.jupiter.api.Test;

class VoiceReplyServiceTtsTextTests {

    @Test
    void cjkCharactersUseWeightTwoAndEnglishUsesWeightOne() {
        assertThat(VoiceReplyService.TtsText.weightedLength("南京abc")).isEqualTo(7);
    }

    @Test
    void unicodeCodePointsAreNotBroken() {
        assertThat(VoiceReplyService.TtsText.weightedLength("a𠮷b")).isEqualTo(4);
    }

    @Test
    void longChineseMarkdownReplyIsLimitedToSafeWeightedLength() {
        TextToSpeechProperties properties = properties(560);
        String longReply = "南京邮电大学是一所以电子信息为特色的高校，在通信工程、电子信息、计算机等方向积累比较深。".repeat(20)
                + "随时跟我说，还想了解什么我帮你参谋。";

        VoiceReplyService.TtsText.PreparedText prepared = VoiceReplyService.TtsText.prepare(longReply, properties.getRequest().getMaxWeightedCharacters());

        assertThat(prepared.text()).doesNotContain("**", "-", "😊", "https://");
        assertThat(prepared.truncated()).isTrue();
        assertThat(VoiceReplyService.TtsText.weightedLength(prepared.text())).isLessThanOrEqualTo(560);
    }

    @Test
    void removesMarkdownListEmojiUrlHtmlWhitespaceAndFillers() {
        TextToSpeechProperties properties = properties(560);
        String result = VoiceReplyService.TtsText.prepare("""
                怎么突然问这个呀？<b>当然可以</b>
                ## 标题
                - **南京邮电大学** 可以重点看通信专业😊

                参考：https://example.com
                随时跟我说，我帮你参谋。
                """, properties.getRequest().getMaxWeightedCharacters()).text();

        assertThat(result)
                .doesNotContain("怎么突然")
                .doesNotContain("当然可以")
                .doesNotContain("##")
                .doesNotContain("-")
                .doesNotContain("**")
                .doesNotContain("😊")
                .doesNotContain("https://")
                .doesNotContain("<b>")
                .doesNotContain("\n")
                .doesNotContain("随时跟我说")
                .doesNotContain("我帮你参谋");
        assertThat(result).contains("南京邮电大学");
    }

    @Test
    void truncatesAtSentenceBoundaryBeforeLimit() {
        TextToSpeechProperties properties = properties(24);
        String result = VoiceReplyService.TtsText.prepare("南京邮电大学是一所高校。第二句会超过限制。", properties.getRequest().getMaxWeightedCharacters()).text();

        assertThat(result).isEqualTo("南京邮电大学是一所高校。");
        assertThat(VoiceReplyService.TtsText.weightedLength(result)).isLessThanOrEqualTo(24);
    }

    @Test
    void firstLongSentenceCanSplitAtComma() {
        TextToSpeechProperties properties = properties(32);
        String result = VoiceReplyService.TtsText.prepare("南京邮电大学通信专业很有特色，后半句超过限制无法加入。", properties.getRequest().getMaxWeightedCharacters()).text();

        assertThat(result).isEqualTo("南京邮电大学通信专业很有特色");
        assertThat(VoiceReplyService.TtsText.weightedLength(result)).isLessThanOrEqualTo(32);
    }

    @Test
    void shortTextIsNotTruncated() {
        TextToSpeechProperties properties = properties(560);
        VoiceReplyService.TtsText.PreparedText prepared = VoiceReplyService.TtsText.prepare("南京邮电大学通信专业很有特色。", properties.getRequest().getMaxWeightedCharacters());

        assertThat(prepared.text()).isEqualTo("南京邮电大学通信专业很有特色。");
        assertThat(prepared.truncated()).isFalse();
    }

    @Test
    void emptyAfterCleaningUsesFallback() {
        TextToSpeechProperties properties = properties(560);
        assertThat(VoiceReplyService.TtsText.prepare("```java\nclass A{}\n``` 😊 https://example.com", properties.getRequest().getMaxWeightedCharacters()).text())
                .isEqualTo(VoiceReplyService.TtsText.FALLBACK_TEXT);
    }

    private TextToSpeechProperties properties(int maxWeightedCharacters) {
        TextToSpeechProperties properties = new TextToSpeechProperties();
        properties.getRequest().setMaxWeightedCharacters(maxWeightedCharacters);
        return properties;
    }
}
