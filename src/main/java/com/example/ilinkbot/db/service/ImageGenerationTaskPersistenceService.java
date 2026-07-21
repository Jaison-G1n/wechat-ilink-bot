package com.example.ilinkbot.db.service;

import com.example.ilinkbot.db.enums.ImageGenerationStatus;
import com.example.ilinkbot.db.enums.ModelProvider;
import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.model.ImageGenerationTaskRecord;
import com.example.ilinkbot.db.repository.ImageGenerationTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ImageGenerationTaskPersistenceService {

    private final BotUserPersistenceService botUserPersistenceService;

    private final ImageGenerationTaskRepository imageGenerationTaskRepository;

    @Transactional
    public ImageGenerationTaskRecord createImageGenerationPending(
            String ilinkUserId,
            Long sourceMessageId,
            String modelName,
            String prompt,
            String negativePrompt,
            String requestedSize
    ) {
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        return imageGenerationTaskRepository.createPending(
                user.id(),
                sourceMessageId,
                ModelProvider.WANX,
                modelName,
                prompt,
                negativePrompt,
                requestedSize
        );
    }

    @Transactional
    public ImageGenerationTaskRecord markSubmitted(long id, String providerTaskId) {
        return imageGenerationTaskRepository.updateProviderTask(id, providerTaskId, ImageGenerationStatus.PENDING);
    }

    @Transactional
    public ImageGenerationTaskRecord updateStatus(
            long id,
            ImageGenerationStatus status,
            String imageUrl,
            String errorCode,
            String errorMessage
    ) {
        return imageGenerationTaskRepository.updateStatus(id, status, imageUrl, errorCode, errorMessage);
    }
}
