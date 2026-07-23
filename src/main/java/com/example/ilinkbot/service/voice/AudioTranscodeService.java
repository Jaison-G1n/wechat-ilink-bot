package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.model.voice.GeneratedAudio;

public interface AudioTranscodeService {

    GeneratedAudio convertToPlayableMp3(GeneratedAudio sourceAudio);
}
