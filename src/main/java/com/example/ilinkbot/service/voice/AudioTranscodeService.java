package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.model.audio.AudioTranscodeResult;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.example.ilinkbot.model.voice.GeneratedVoice;

public interface AudioTranscodeService {

    AudioTranscodeResult normalizeForVoice(GeneratedAudio sourceAudio);

    GeneratedVoice encodeToSilk(AudioTranscodeResult normalizedAudio);

    GeneratedAudio convertToPlayableMp3(GeneratedAudio sourceAudio);
}
