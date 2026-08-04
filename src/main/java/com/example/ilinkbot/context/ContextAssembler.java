package com.example.ilinkbot.context;

import com.example.ilinkbot.db.model.skill.SkillConfirmationRecord;
import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.model.memory.UserMemory;
import com.example.ilinkbot.service.memory.UserMemoryService;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationRuntime;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStore;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 路由前只加载轻量上下文：当前消息、active Skill 状态、expectedInput、待确认摘要。 */
@Component
@RequiredArgsConstructor
public class ContextAssembler {

    private final RuntimeContextStore runtimeContextStore;
    private final SkillSessionStore sessionStore;
    private final ConfirmationRuntime confirmationRuntime;
    private final UserMemoryService userMemoryService;
    private final SkillRuntimeProperties properties;

    public AssembledContext assemble(RequestContext request) {
        ConversationRuntimeContext runtime = runtimeContextStore.loadOrCreate(
                request.conversationId(), request.resolvedDatabaseUserId());
        Optional<SkillSession> active = runtime.activeSkillSessionId() == null ? Optional.empty()
                : sessionStore.findById(runtime.activeSkillSessionId(), request.resolvedDatabaseUserId());
        Optional<SkillConfirmationRecord> pending = active
                .flatMap(session -> confirmationRuntime.pendingForSession(session.sessionId()));
        List<UserMemory> activeMemories = userMemoryService.listActive(
                request.resolvedDatabaseUserId(), properties.getMaxMemoryItems());
        return new AssembledContext(request, runtime, active, pending, activeMemories);
    }

    public record AssembledContext(
            RequestContext request,
            ConversationRuntimeContext runtime,
            Optional<SkillSession> activeSession,
            Optional<SkillConfirmationRecord> pendingConfirmation,
            List<UserMemory> activeMemories
    ) {
        public AssembledContext {
            activeSession = activeSession == null ? Optional.empty() : activeSession;
            pendingConfirmation = pendingConfirmation == null ? Optional.empty() : pendingConfirmation;
            activeMemories = activeMemories == null ? List.of() : List.copyOf(activeMemories);
        }
    }
}
