package com.example.ilinkbot.db.service;

import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.model.GenerationContextRecord;
import com.example.ilinkbot.db.repository.GenerationContextRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GenerationContextService {

    private final BotUserPersistenceService botUserPersistenceService;

    private final GenerationContextRepository generationContextRepository;

    @Transactional(readOnly = true)
    public Optional<GenerationContextRecord> findByIlinkUserId(String ilinkUserId) {
        return botUserPersistenceService.findByIlinkUserId(ilinkUserId)
                .flatMap(user -> generationContextRepository.findByUserId(user.id()));
    }

    @Transactional
    public GenerationContextRecord updateLatestPrompt(
            String ilinkUserId,
            String latestPrompt,
            String latestSize,
            String latestImageUrl,
            Long latestTaskId
    ) {
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        return generationContextRepository.upsertLatest(
                user.id(),
                latestPrompt,
                latestSize,
                latestImageUrl,
                latestTaskId
        );
    }
}
