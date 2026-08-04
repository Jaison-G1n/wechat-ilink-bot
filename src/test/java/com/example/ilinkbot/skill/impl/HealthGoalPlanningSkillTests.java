package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.service.energy.HealthEnergyCalculator;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HealthGoalPlanningSkillTests {

    private final UserHealthProfileService profileService = mock(UserHealthProfileService.class);
    private final HealthGoalPlanningSkill skill =
            new HealthGoalPlanningSkill(profileService, new HealthEnergyCalculator());
    private final ClockProvider clock = new ClockProvider();
    private RequestContext context;

    @BeforeEach
    void setUp() {
        context = new RequestContext("u1", 1L, "conv1", "WECHAT", "bot", "zh-CN", "Asia/Shanghai",
                "req", "trc", "test", Instant.now(), true, List.of(), List.of(), null);
    }

    @Test
    void viewProfileIsReadOnlyAndReturnsData() {
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        SkillResult<Object> result = skill.handle(context, session("VIEW_PROFILE"),
                new HealthGoalPlanningSkill.HealthGoalParameters(null, null, null, null, null, null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat((Map<String, Object>) result.structuredData()).containsEntry("weightKg", 70.0);
    }

    @Test
    void updateProfileRequiresConfirmationWithBeforeAfterPreview() {
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        SkillResult<Object> result = skill.handle(context, session("UPDATE_PROFILE"),
                new HealthGoalPlanningSkill.HealthGoalParameters(72.0, null, null, null, null, "FAT_LOSS", null));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        ActionPreview preview = result.preview();
        assertThat(preview.after()).containsEntry("weightKg", 72.0);
        assertThat(preview.after()).containsEntry("goal", "FAT_LOSS");
        assertThat(preview.before()).containsEntry("weightKg", 70.0);
    }

    @Test
    void confirmedUpdateWritesProfileAndDoesNotTouchEnergyIn() {
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        when(profileService.saveOrUpdate(1L, 72.0, 175.0, 30, "MALE", "MODERATELY_ACTIVE", "FAT_LOSS", "不吃辣"))
                .thenReturn(profile());
        SkillResult<Object> result = skill.executeConfirmed(context, session("UPDATE_PROFILE"),
                new HealthGoalPlanningSkill.HealthGoalParameters(
                        72.0, null, null, null, null, "FAT_LOSS", null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(profileService).saveOrUpdate(1L, 72.0, 175.0, 30, "MALE", "MODERATELY_ACTIVE", "FAT_LOSS", "不吃辣");
    }

    @Test
    void calculateTargetUsesPureCalculatorAndDoesNotRepresentActualIntake() {
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        SkillResult<Object> result = skill.handle(context, session("CALCULATE_TARGET"),
                new HealthGoalPlanningSkill.HealthGoalParameters(null, null, null, null, null, null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        HealthEnergyCalculator.EnergyTargets targets =
                (HealthEnergyCalculator.EnergyTargets) result.structuredData();
        assertThat(targets.bmr().doubleValue()).isGreaterThan(0);
        assertThat(result.userMessage()).contains("参考估算");
    }

    @Test
    void setGoalWithoutGoalAsksForInput() {
        SkillResult<Object> result = skill.handle(context, session("SET_GOAL"),
                new HealthGoalPlanningSkill.HealthGoalParameters(null, null, null, null, null, null, null));
        assertThat(result.status()).isEqualTo(SkillStatus.NEEDS_INPUT);
    }

    private UserHealthProfileRecord profile() {
        return new UserHealthProfileRecord(1L, 1L, 70.0, 175.0, 30, "MALE", "MODERATELY_ACTIVE",
                "MAINTENANCE", "不吃辣", OffsetDateTime.now(), OffsetDateTime.now());
    }

    private SkillSession session(String action) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "HEALTH_GOAL_PLANNING", 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(), null, "topic", Map.of(),
                null, null, 1, now.plusSeconds(3600), now, now, 0);
    }
}
