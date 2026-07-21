package com.example.ilinkbot.db.service;

import com.example.ilinkbot.db.enums.ModelCapability;
import com.example.ilinkbot.db.enums.ModelProvider;
import com.example.ilinkbot.db.model.ModelCallLogRecord;
import com.example.ilinkbot.db.repository.ModelCallLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ModelCallLogPersistenceService {

    private final ModelCallLogRepository modelCallLogRepository;

    @Transactional
    public ModelCallLogRecord start(
            Long userId,
            Long messageId,
            ModelProvider provider,
            ModelCapability capability,
            String modelName
    ) {
        return modelCallLogRepository.insertStarted(userId, messageId, provider, capability, modelName);
    }

    @Transactional
    public ModelCallLogRecord markSucceeded(
            long id,
            String requestId,
            long latencyMs,
            Integer promptTokens,
            Integer completionTokens
    ) {
        return modelCallLogRepository.markSucceeded(id, requestId, latencyMs, promptTokens, completionTokens);
    }

    @Transactional
    public ModelCallLogRecord markFailed(long id, String errorCode, String errorMessage, long latencyMs) {
        return modelCallLogRepository.markFailed(id, errorCode, errorMessage, latencyMs);
    }
}
