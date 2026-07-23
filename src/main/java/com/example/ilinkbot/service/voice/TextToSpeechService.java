package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.model.voice.GeneratedAudio;

public interface TextToSpeechService {

    GeneratedAudio synthesize(String text);

    /**
     * Synthesize speech with a specific voice ID, overriding the default.
     */
    GeneratedAudio synthesize(String text, String voiceId);
}
