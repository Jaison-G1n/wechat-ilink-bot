package com.example.ilinkbot.service.voice.impl;

import com.example.ilinkbot.client.TextToSpeechModelClient;
import com.example.ilinkbot.config.TextToSpeechProperties;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.service.voice.TextToSpeechService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashScopeTextToSpeechService implements TextToSpeechService {

    private final TextToSpeechModelClient client;

    private final TextToSpeechProperties properties;

    @PostConstruct
    void logConfiguration() {
        log.info(
                "TTS configuration model={} voiceId={} maxWeightedCharacters={}",
                properties.getModel().getName(),
                properties.maskedVoiceId(),
                properties.getRequest().getMaxWeightedCharacters()
        );
    }

    @Override
    public GeneratedAudio synthesize(String text) {
        return client.synthesize(text, properties);
    }
}
