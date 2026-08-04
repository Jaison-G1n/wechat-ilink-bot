package com.example.ilinkbot.context;

import com.example.ilinkbot.db.repository.skill.ConversationRuntimeContextRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RuntimeContextStore {

    private final ConversationRuntimeContextRepository repository;
    private final ClockProvider clockProvider;

    public ConversationRuntimeContext loadOrCreate(String conversationId, long userId) {
        return repository.findByConversationAndUser(conversationId, userId)
                .orElseGet(() -> new ConversationRuntimeContext(
                        0, conversationId, userId, null, List.of(), null, null, null, 0, 1,
                        clockProvider.now()));
    }

    public ConversationRuntimeContext save(ConversationRuntimeContext context) {
        return repository.upsert(context);
    }

    Instant now() {
        return clockProvider.now();
    }
}
