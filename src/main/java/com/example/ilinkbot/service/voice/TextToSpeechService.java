package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.model.voice.GeneratedAudio;

public interface TextToSpeechService {

    GeneratedAudio synthesize(String text);
}
