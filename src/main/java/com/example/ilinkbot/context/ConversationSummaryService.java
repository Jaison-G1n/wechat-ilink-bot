package com.example.ilinkbot.context;

import com.example.ilinkbot.db.repository.skill.ConversationSummaryRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 会话摘要：确定性状态生成，不逐条调用模型。 */
@Component
@RequiredArgsConstructor
public class ConversationSummaryService {

    private final ConversationSummaryRepository repository;
    private final ClockProvider clockProvider;

    public ConversationSummary update(
            ConversationRuntimeContext runtime,
            String topic,
            String goal,
            List<String> constraints,
            List<String> decisions,
            List<String> openItems
    ) {
        Instant now = clockProvider.now();
        ConversationSummary summary = new ConversationSummary(
                0, runtime.userId(), runtime.conversationId(), topic, goal,
                constraints == null ? List.of() : constraints,
                decisions == null ? List.of() : decisions,
                openItems == null ? List.of() : openItems,
                runtime.activeSkillSessionId(),
                runtime.pausedSkillSessionIds(),
                now, now, 0);
        return repository.upsert(summary);
    }

    public Optional<ConversationSummary> find(long userId, String conversationId) {
        return repository.findByUserAndConversation(userId, conversationId);
    }
}
