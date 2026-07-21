package com.example.ilinkbot.service.voice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class VoiceReplyServiceAudioFileNameTests {

    @Test
    void generatesChineseIntroductionTitle() {
        assertThat(VoiceReplyService.AudioFileName.generate("南京邮电大学是一所以电子信息为特色的高校。学校实力不错。"))
                .isEqualTo("南京邮电大学介绍.mp3");
    }

    @Test
    void titleBodyDoesNotExceedTenUnicodeCodePoints() {
        String fileName = VoiceReplyService.AudioFileName.generate("这是一个特别特别特别长的标题内容，需要被截断。");

        assertThat(title(fileName).codePointCount(0, title(fileName).length())).isLessThanOrEqualTo(10);
    }

    @Test
    void mp3ExtensionDoesNotCountTowardTitleLimit() {
        String fileName = VoiceReplyService.AudioFileName.generate("Spring Boot 可以简化 Spring 应用配置和启动。");

        assertThat(fileName).endsWith(".mp3");
        assertThat(title(fileName)).isEqualTo("SpringBoot");
    }

    @Test
    void blankReplyUsesFallback() {
        assertThat(VoiceReplyService.AudioFileName.generate("   ")).isEqualTo("AI语音回答.mp3");
    }

    @Test
    void removesMarkdownHeading() {
        assertThat(VoiceReplyService.AudioFileName.generate("# 南京邮电大学介绍\n学校以通信见长。"))
                .isEqualTo("南京邮电大学介绍.mp3");
    }

    @Test
    void removesCodeBlocks() {
        assertThat(VoiceReplyService.AudioFileName.generate("```java\nSystem.out.println(1);\n```\n南京邮电大学是一所高校。"))
                .isEqualTo("南京邮电大学介绍.mp3");
    }

    @Test
    void removesInlineCodeMarkers() {
        assertThat(VoiceReplyService.AudioFileName.generate("`Spring Boot` 可以简化配置。"))
                .isEqualTo("SpringBoot.mp3");
    }

    @Test
    void removesUrls() {
        assertThat(VoiceReplyService.AudioFileName.generate("南京邮电大学是高校，详情见 https://example.com/a?b=1 。"))
                .isEqualTo("南京邮电大学介绍.mp3");
    }

    @Test
    void removesHtmlTags() {
        assertThat(VoiceReplyService.AudioFileName.generate("<p>南京邮电大学是一所高校。</p>"))
                .isEqualTo("南京邮电大学介绍.mp3");
    }

    @Test
    void removesWindowsIllegalFilenameCharacters() {
        assertThat(VoiceReplyService.AudioFileName.generate("Java/:*?\"<>|介绍。"))
                .isEqualTo("Java介绍.mp3");
    }

    @Test
    void newlineUsesFirstValidSegment() {
        assertThat(VoiceReplyService.AudioFileName.generate("\n\n南京天气比较炎热\n建议注意防晒"))
                .isEqualTo("南京天气提醒.mp3");
    }

    @Test
    void removesLeadingFillers() {
        assertThat(VoiceReplyService.AudioFileName.generate("好的，南京邮电大学是一所以电子信息为特色的高校。"))
                .isEqualTo("南京邮电大学介绍.mp3");
    }

    @Test
    void trimsTrailingChinesePunctuation() {
        assertThat(VoiceReplyService.AudioFileName.generate("南京天气提醒，"))
                .isEqualTo("南京天气提醒.mp3");
    }

    @Test
    void trimsTrailingPunctuationAfterUnicodeTruncation() {
        String fileName = VoiceReplyService.AudioFileName.generate("南京邮电大学，主要优势包括通信工程……");

        assertThat(title(fileName)).doesNotEndWith("，");
        assertThat(title(fileName)).doesNotEndWith("……");
        assertThat(fileName).endsWith(".mp3");
    }

    @Test
    void fallbackFailureTextDoesNotKeepTrailingCommaBeforeExtension() {
        assertThat(VoiceReplyService.AudioFileName.generate("AI服务暂时不可用，"))
                .isEqualTo("AI服务暂时不可用.mp3");
    }

    @Test
    void titleDoesNotEndWithChineseOrEnglishPunctuation() {
        String[] punctuated = {"南京天气提醒。", "南京天气提醒!", "南京天气提醒?", "南京天气提醒；", "南京天气提醒:", "南京天气提醒 "};

        for (String text : punctuated) {
            assertThat(title(VoiceReplyService.AudioFileName.generate(text))).doesNotMatch(".*[，。！？；：、…—\\-,.!?;:\\s]$");
        }
    }

    @Test
    void removesEmojiWithoutSubstringFailure() {
        assertThat(VoiceReplyService.AudioFileName.generate("南京天气😊比较炎热。"))
                .isEqualTo("南京天气提醒.mp3");
    }

    @Test
    void doesNotSplitUnicodeSurrogatePairs() {
        String fileName = VoiceReplyService.AudioFileName.generate("abcdefghij𠮷klmnop");

        assertThat(title(fileName).codePoints().toArray()).doesNotContain(0xD842, 0xDFB7);
        assertThat(title(fileName).codePointCount(0, title(fileName).length())).isEqualTo(10);
    }

    @Test
    void englishTitleCanBeGenerated() {
        assertThat(VoiceReplyService.AudioFileName.generate("Java is a programming language."))
                .isEqualTo("Java\u4ecb\u7ecd.mp3");
    }

    @Test
    void mixedChineseAndEnglishTitleCanBeGenerated() {
        assertThat(VoiceReplyService.AudioFileName.generate("Qwen 模型可以处理多模态任务。"))
                .isEqualTo("Qwen模型介绍.mp3");
    }

    @Test
    void emptyAfterCleaningUsesFallback() {
        assertThat(VoiceReplyService.AudioFileName.generate("```x```\nhttps://example.com<br>😊"))
                .isEqualTo("AI语音回答.mp3");
    }

    private String title(String fileName) {
        return fileName.substring(0, fileName.length() - ".mp3".length());
    }
}
