package com.example.ilinkbot.service.memory;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.model.memory.UserMemory;
import com.example.ilinkbot.model.memory.UserMemoryScope;
import com.example.ilinkbot.model.memory.UserMemorySource;
import com.example.ilinkbot.model.memory.UserMemoryStatus;
import com.example.ilinkbot.db.repository.memory.UserMemoryRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 显式用户长期偏好记忆：只有用户明确要求保存/查看/删除才写入，模型推断不自动保存。 */
@Service
@RequiredArgsConstructor
public class UserMemoryService {

    private final UserMemoryRepository repository;
    private final ClockProvider clockProvider;

    public List<UserMemory> listActive(long userId, int limit) {
        return repository.findActiveByUser(userId, limit);
    }

    public Optional<UserMemory> findActiveByKey(long userId, UserMemoryScope scope, String memoryKey) {
        return repository.findActiveByKey(userId, scope, memoryKey);
    }

    /** 保存或更新：同一 scope+key 只保留一个 ACTIVE 版本，避免冲突事实。 */
    public UserMemory save(long userId, UserMemoryScope scope, String memoryKey, String value,
            String normalizedValue) {
        repository.invalidateActive(userId, scope, memoryKey);
        Instant now = clockProvider.now();
        return repository.insert(new UserMemory(
                0, userId, scope, memoryKey, value,
                normalizedValue == null ? value : normalizedValue,
                UserMemorySource.USER_EXPLICIT, 100, true, UserMemoryStatus.ACTIVE,
                null, now, now, 0));
    }

    public void forget(long userId, UserMemoryScope scope, String memoryKey) {
        repository.markDeleted(userId, scope, memoryKey);
    }
}
