package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.repository.UserHealthProfileRepository;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserHealthProfileService {

    private final UserHealthProfileRepository repository;

    @Transactional
    public UserHealthProfileRecord saveOrUpdate(long userId, double weightKg, Double heightCm,
                                                  Integer age, String gender,
                                                  String activityLevel, String goal) {
        UserHealthProfileRecord record = new UserHealthProfileRecord(
                0L, userId, weightKg, heightCm, age, gender,
                activityLevel, goal, OffsetDateTime.now(), OffsetDateTime.now()
        );
        UserHealthProfileRecord saved = repository.upsert(record);
        log.info("User health profile saved/updated userId={} weightKg={} goal={}", userId, weightKg, goal);
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<UserHealthProfileRecord> findByUserId(long userId) {
        return repository.findByUserId(userId);
    }

    @Transactional(readOnly = true)
    public double getWeightKg(long userId) {
        return repository.findByUserId(userId)
                .map(UserHealthProfileRecord::weightKg)
                .orElseThrow(() -> new IllegalStateException(
                        "User health profile not found for userId=" + userId));
    }
}
