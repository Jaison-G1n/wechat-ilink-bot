package com.example.ilinkbot.db.service;

import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.repository.BotUserRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class BotUserPersistenceService {

    private final BotUserRepository botUserRepository;

    @Transactional
    public BotUserRecord findOrCreate(String ilinkUserId) {
        return findOrCreate(ilinkUserId, null);
    }

    @Transactional
    public BotUserRecord findOrCreate(String ilinkUserId, String nickname) {
        if (!StringUtils.hasText(ilinkUserId)) {
            throw new IllegalArgumentException("ilinkUserId must not be blank");
        }
        return botUserRepository.upsertSeen(ilinkUserId, nickname);
    }

    @Transactional(readOnly = true)
    public Optional<BotUserRecord> findByIlinkUserId(String ilinkUserId) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return Optional.empty();
        }
        return botUserRepository.findByIlinkUserId(ilinkUserId);
    }

    @Transactional
    public void updatePreferredVoice(String ilinkUserId, String voiceId) {
        if (!StringUtils.hasText(ilinkUserId) || !StringUtils.hasText(voiceId)) {
            return;
        }
        botUserRepository.updatePreferredVoice(ilinkUserId, voiceId);
    }

    @Transactional(readOnly = true)
    public Optional<String> getPreferredVoice(String ilinkUserId) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return Optional.empty();
        }
        return botUserRepository.findPreferredVoiceByIlinkUserId(ilinkUserId);
    }
}
