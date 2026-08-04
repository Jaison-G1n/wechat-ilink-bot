package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.memory.UserMemory;
import com.example.ilinkbot.model.memory.UserMemoryScope;
import com.example.ilinkbot.model.memory.UserMemorySource;
import com.example.ilinkbot.model.memory.UserMemoryStatus;
import com.example.ilinkbot.service.memory.UserMemoryService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserPreferenceMemorySkillTests {

    private final UserMemoryService memoryService = mock(UserMemoryService.class);
    private final UserPreferenceMemorySkill skill = new UserPreferenceMemorySkill(memoryService);
    private final ClockProvider clock = new ClockProvider();
    private RequestContext context;

    @BeforeEach
    void setUp() {
        context = new RequestContext("u1", 1L, "conv1", "WECHAT", "bot", "zh-CN", "Asia/Shanghai",
                "req", "trc", "记住我不吃辣", Instant.now(), true, List.of(), List.of(), null);
    }

    @Test
    void rememberPreferenceEntersConfirmationAndDoesNotWriteYet() {
        SkillResult<?> result = skill.handle(context, session("REMEMBER_PREFERENCE"),
                skill.fromParameters(Map.of("userText", "记住我不吃辣")));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        ActionPreview preview = result.preview();
        assertThat(preview.after()).containsEntry("scope", "FOOD_PREFERENCE");
        verify(memoryService, never()).save(any(Long.class), any(), anyString(), anyString(), anyString());
    }

    @Test
    void confirmedRememberSavesSingleActiveVersion() {
        when(memoryService.save(eq(1L), eq(UserMemoryScope.FOOD_PREFERENCE), eq("不吃辣"),
                eq("不吃辣"), eq("不吃辣"))).thenReturn(memory());
        SkillResult<?> result = skill.executeConfirmed(context, session("REMEMBER_PREFERENCE"),
                new UserPreferenceMemorySkill.MemoryParameters(UserMemoryScope.FOOD_PREFERENCE,
                        "不吃辣", "不吃辣"));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(memoryService).save(eq(1L), eq(UserMemoryScope.FOOD_PREFERENCE), eq("不吃辣"),
                eq("不吃辣"), eq("不吃辣"));
    }

    @Test
    void vagueExpressionDoesNotBecomeMemory() {
        UserPreferenceMemorySkill.MemoryParameters parameters =
                skill.fromParameters(Map.of("userText", "好"));
        assertThat(parameters.scope()).isNull();
        assertThat(parameters.memoryKey()).isNull();
        SkillResult<?> result = skill.handle(context, session("REMEMBER_PREFERENCE"), parameters);
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
        verify(memoryService, never()).save(any(Long.class), any(), anyString(), anyString(), anyString());
    }

    @Test
    void forgetRequiresConfirmationThenDeletes() {
        when(memoryService.findActiveByKey(1L, UserMemoryScope.FOOD_PREFERENCE, "不吃辣"))
                .thenReturn(Optional.of(memory()));
        SkillResult<?> prepared = skill.handle(context, session("FORGET_PREFERENCE"),
                new UserPreferenceMemorySkill.MemoryParameters(UserMemoryScope.FOOD_PREFERENCE,
                        "不吃辣", ""));
        assertThat(prepared.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);

        SkillResult<?> executed = skill.executeConfirmed(context, session("FORGET_PREFERENCE"),
                new UserPreferenceMemorySkill.MemoryParameters(UserMemoryScope.FOOD_PREFERENCE,
                        "不吃辣", ""));
        assertThat(executed.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(memoryService).forget(1L, UserMemoryScope.FOOD_PREFERENCE, "不吃辣");
    }

    @Test
    void listMemoriesIsReadOnly() {
        when(memoryService.listActive(1L, 50)).thenReturn(List.of(memory()));
        SkillResult<?> result = skill.handle(context, session("LIST_MEMORIES"),
                new UserPreferenceMemorySkill.MemoryParameters(null, null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(result.userMessage()).contains("不吃辣");
        verify(memoryService, never()).save(any(Long.class), any(), anyString(), anyString(), anyString());
    }

    private UserMemory memory() {
        Instant now = Instant.now();
        return new UserMemory(1L, 1L, UserMemoryScope.FOOD_PREFERENCE, "不吃辣", "不吃辣",
                "不吃辣", UserMemorySource.USER_EXPLICIT, 100, true, UserMemoryStatus.ACTIVE,
                null, now, now, 0);
    }

    private SkillSession session(String action) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "USER_PREFERENCE_MEMORY", 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(), null, "topic", Map.of(),
                null, null, 1, now.plusSeconds(3600), now, now, 0);
    }
}
