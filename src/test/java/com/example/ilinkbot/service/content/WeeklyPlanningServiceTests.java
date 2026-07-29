package com.example.ilinkbot.service.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.GeneratePlanRequest;
import com.example.ilinkbot.model.content.dto.WeeklyPlanResult;
import com.example.ilinkbot.service.health.HealthPlanningService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WeeklyPlanningServiceTests {

    private final BotUserResolver userResolver = mock();
    private final WeeklyPlanRepository weeklyPlanRepository = mock();
    private final DailyContentPlanRepository dailyContentPlanRepository = mock();
    private final HealthPlanningService healthPlanningService = mock();
    private final WeeklyPlanningService service = new WeeklyPlanningService(
            userResolver, weeklyPlanRepository, dailyContentPlanRepository, healthPlanningService);

    @Test
    void rejectsMissingFields() {
        assertThat(service.generateWeeklyPlan(null).success()).isFalse();
        assertThat(service.generateWeeklyPlan(new GeneratePlanRequest(null, "2026-07-27",
                2, 40, null, null, null, null, null, null, null)).success()).isFalse();
        assertThat(service.generateWeeklyPlan(new GeneratePlanRequest("u1", null,
                2, 40, null, null, null, null, null, null, null)).success()).isFalse();
        assertThat(service.generateWeeklyPlan(new GeneratePlanRequest("u1", "2026-07-27",
                2, 40, null, null, null, null, null, null, null)).success()).isFalse();
    }

    @Test
    void rejectsUnknownUser() {
        when(userResolver.requireDatabaseUserId("unknown")).thenThrow(
                new IllegalArgumentException("no user"));
        assertThatThrownBy(() -> service.generateWeeklyPlan(new GeneratePlanRequest("unknown",
                "2026-07-27", 2, 40, null, null, null, null, null, null, "key1")))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("no user");
    }

    @Test
    void returnsExistingPlanOnIdempotentCall() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        OffsetDateTime now = OffsetDateTime.now();
        WeeklyPlanRecord existing = new WeeklyPlanRecord(42L, 1L, "2026-07-27",
                "{\"meal\":\"test\"}", "{\"workout\":\"test\"}", "[\"周一·饮食日记\"]",
                "[]", "{}", null, "key1", now, now, now);
        when(weeklyPlanRepository.findByUniqueKey(1L, "key1")).thenReturn(Optional.of(existing));
        when(dailyContentPlanRepository.findByWeeklyPlanId(42L)).thenReturn(List.of());

        WeeklyPlanResult result = service.generateWeeklyPlan(new GeneratePlanRequest("u1",
                "2026-07-27", 2, 40, null, null, null, null, null, null, "key1"));
        assertThat(result.success()).isTrue();
        assertThat(result.planId()).isEqualTo(42L);
        verify(healthPlanningService, never()).plan(anyString(), any());
    }

    @Test
    void failsOnHealthPlanningError() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(weeklyPlanRepository.findByUniqueKey(1L, "key1")).thenReturn(Optional.empty());
        var healthResult = com.example.ilinkbot.model.health.HealthPlanningResult.failure(
                "HEALTH_PROFILE_REQUIRED", "profile missing", List.of("profile"), List.of());
        // 修复点：传原始 iLinkUserId 直传
        when(healthPlanningService.plan(eq("u1"), any())).thenReturn(healthResult);

        WeeklyPlanResult result = service.generateWeeklyPlan(new GeneratePlanRequest("u1",
                "2026-07-27", 2, 40, null, null, null, null, null, null, "key1"));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("HEALTH_PROFILE_REQUIRED");
    }

    @Test
    void getCurrentWeekPlanReturnsNotFoundForMissingWeek() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(weeklyPlanRepository.findCurrentByUser(1L, "2026-08-03")).thenReturn(Optional.empty());
        WeeklyPlanResult result = service.getCurrentWeekPlan("u1", "2026-08-03");
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("NOT_FOUND");
    }

    @Test
    void getCurrentWeekPlanFailsOnMissingUserId() {
        assertThat(service.getCurrentWeekPlan(null, "2026-08-03").success()).isFalse();
        assertThat(service.getCurrentWeekPlan("u1", null).success()).isFalse();
    }
}
