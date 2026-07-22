package com.example.ilinkbot.intent;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class VoiceReplyIntentDetectorTests {

    private final VoiceReplyIntentDetector detector = new VoiceReplyIntentDetector();

    @Test
    void normalQuestionDoesNotTriggerVoiceReply() {
        assertThat(detector.detect("Spring Boot是什么？").voiceRequested()).isFalse();
    }

    @Test
    void voiceConceptQuestionsDoNotTriggerVoiceReply() {
        assertThat(detector.detect("语音识别是什么").voiceRequested()).isFalse();
        assertThat(detector.detect("SILK语音格式是什么").voiceRequested()).isFalse();
    }

    @Test
    void answerCurrentCommandExtractsCleanedText() {
        VoiceReplyIntent intent = detector.detect("用语音回答：介绍Java");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.ANSWER_CURRENT);
        assertThat(intent.cleanedText()).isEqualTo("介绍Java");
    }

    @Test
    void answerCurrentCommandSupportsVoiceReplyMePhrase() {
        VoiceReplyIntent intent = detector.detect("用语音回复我南京邮电大学");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.ANSWER_CURRENT);
        assertThat(intent.cleanedText()).isEqualTo("南京邮电大学");
    }

    @Test
    void compoundVoiceAndSubtitleVideoCommandKeepsBothIntentsAndCleansQuestion() {
        VoiceReplyIntent intent = detector.detect("语音回复我 今天杭州天气怎么样 并生成视频字幕");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.ANSWER_CURRENT);
        assertThat(intent.cleanedText()).isEqualTo("今天杭州天气怎么样");
        assertThat(intent.subtitleVideoRequested()).isTrue();
    }

    @Test
    void questionAboutGeneratingVideoSubtitlesDoesNotRequestVideo() {
        VoiceReplyIntent intent = detector.detect("语音回复我 如何生成视频字幕");

        assertThat(intent.cleanedText()).isEqualTo("如何生成视频字幕");
        assertThat(intent.subtitleVideoRequested()).isFalse();
    }

    @Test
    void readTextCommandExtractsLiteralTextWithoutLlmAnswering() {
        VoiceReplyIntent intent = detector.detect("请朗读南京邮电大学，并用语音回复给我");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.READ_TEXT);
        assertThat(intent.cleanedText()).isEqualTo("南京邮电大学");
    }

    @Test
    void colonReadTextCommandDoesNotRequireExtraVoiceWords() {
        VoiceReplyIntent intent = detector.detect("朗读：南京邮电大学");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.READ_TEXT);
        assertThat(intent.cleanedText()).isEqualTo("南京邮电大学");
    }

    @Test
    void readTextCommandSupportsGiveMeReadAloudPhrase() {
        VoiceReplyIntent intent = detector.detect("给我朗读一下南京邮电大学");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.READ_TEXT);
        assertThat(intent.cleanedText()).isEqualTo("南京邮电大学");
    }

    @Test
    void readLastReplyCommandIsDetected() {
        VoiceReplyIntent intent = detector.detect("读一下上一条回答");

        assertThat(intent.type()).isEqualTo(VoiceReplyRequestType.READ_LAST_REPLY);
    }
}
