package com.example.ilinkbot.service.user;

import com.example.ilinkbot.db.service.BotUserPersistenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Resolves the trusted iLink identity to the internal database key. */
@Component
@RequiredArgsConstructor
public class BotUserResolver {

    private static final String USER_ID_CONTEXT_KEY = "userId";

    private final BotUserPersistenceService botUserPersistenceService;

    public long requireDatabaseUserId(String ilinkUserId) {
        if (!StringUtils.hasText(ilinkUserId)) {
            throw new UserContextRequiredException();
        }
        return botUserPersistenceService.findOrCreate(ilinkUserId.trim()).id();
    }

    public long requireDatabaseUserId(ToolContext context) {
        if (context == null || context.getContext() == null) {
            throw new UserContextRequiredException();
        }
        Object value = context.getContext().get(USER_ID_CONTEXT_KEY);
        return requireDatabaseUserId(value == null ? null : value.toString());
    }

    public static final class UserContextRequiredException extends IllegalArgumentException {
        public UserContextRequiredException() {
            super("trusted user context is required");
        }
    }
}
