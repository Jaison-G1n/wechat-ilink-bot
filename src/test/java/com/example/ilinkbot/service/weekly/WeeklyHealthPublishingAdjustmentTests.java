package com.example.ilinkbot.service.weekly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPublishTaskRecord;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPublishTaskRepository;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.weekly.WeeklyDayPlan;
import com.example.ilinkbot.model.weekly.WeeklyMenuGenerationResult;
import com.example.ilinkbot.service.content.DailyContentService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class WeeklyHealthPublishingAdjustmentTests {

    /** Adjustment reuses persisted parameters and creates another preview without publishing. */
    @Test
    void adjustmentReusesPersistedPlanParameters() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        PantryService pantryService = mock(PantryService.class);
        WeeklyPlanRepository planRepository = mock(WeeklyPlanRepository.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyMenuGenerationService menuService = mock(WeeklyMenuGenerationService.class);
        ExecutorService executor = mock(ExecutorService.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, pantryService, planRepository, taskRepository,
                null, null, null, null, menuService, executor);
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        WeeklyPublishTaskRecord pending = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "AWAITING_CONFIRMATION", "20:00", "Asia/Shanghai",
                "old-key", "", null, null);
        when(taskRepository.findLatestPending(7L)).thenReturn(Optional.of(pending));
        WeeklyPlanRecord oldPlan = new WeeklyPlanRecord(
                8L, 7L, "2026-08-03", "{}", "{}", "[]", "[]",
                "{\"peopleCount\":1,\"budget\":200,\"publishTime\":\"20:00\",\"dietaryRestrictions\":\"不吃辣\"}",
                null, "old-key", null, null, null);
        when(planRepository.findByIdAndUserId(8L, 7L)).thenReturn(Optional.of(oldPlan));
        when(pantryService.listByDatabaseUserId(7L)).thenReturn(PantryResult.list(List.of()));
        List<WeeklyDayPlan> days = IntStream.range(0, 7)
                .mapToObj(index -> new WeeklyDayPlan(
                        LocalDate.of(2026, 8, 3).plusDays(index), List.of(), null, null))
                .toList();
        when(menuService.generate(eq(LocalDate.of(2026, 8, 3)), eq(1),
                eq(new BigDecimal("200")), anyString(), eq(List.of())))
                .thenReturn(WeeklyMenuGenerationResult.success(days));
        WeeklyPlanRecord newPlan = new WeeklyPlanRecord(
                9L, 7L, "2026-08-03", "{}", "{}", "[]", "[]", "{}",
                null, "new-key", null, null, null);
        when(planRepository.insert(anyLong(), anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), any(), anyString())).thenReturn(newPlan);
        when(taskRepository.insert(eq(7L), eq(9L), eq("20:00"), eq("Asia/Shanghai"), anyString()))
                .thenReturn(new WeeklyPublishTaskRecord(
                        3L, 7L, 9L, "AWAITING_CONFIRMATION", "20:00", "Asia/Shanghai",
                        "new-key", "", null, null));

        var result = service.adjust("wx-user", null, "把周三换成鸡胸肉");

        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("AWAITING_CONFIRMATION");
        verify(menuService).generate(eq(LocalDate.of(2026, 8, 3)), eq(1),
                eq(new BigDecimal("200")), contains("把周三换成鸡胸肉"), eq(List.of()));
        verify(executor, org.mockito.Mockito.never()).submit(any(Runnable.class));
    }

    /** 幂等复用已有计划时，菜单已通过预算门槛，预览必须显示预算内而非超出预算。 */
    @Test
    void prepareReusesExistingPlanAndReportsWithinBudget() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        PantryService pantryService = mock(PantryService.class);
        WeeklyPlanRepository planRepository = mock(WeeklyPlanRepository.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyMenuGenerationService menuService = mock(WeeklyMenuGenerationService.class);
        ExecutorService executor = mock(ExecutorService.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, pantryService, planRepository, taskRepository,
                null, null, null, null, menuService, executor);
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        String uniqueKey = "wechat_weekly_health_7_2026-08-03";
        WeeklyPlanRecord plan = new WeeklyPlanRecord(
                8L, 7L, "2026-08-03", "{}", "{}", "[]", "[]",
                "{\"peopleCount\":1,\"budget\":200,\"publishTime\":\"20:00\",\"dietaryRestrictions\":\"不吃辣\"}",
                null, uniqueKey, null, null, null);
        WeeklyPublishTaskRecord task = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "AWAITING_CONFIRMATION", "20:00", "Asia/Shanghai",
                uniqueKey, "", null, null);
        when(planRepository.findByUniqueKey(eq(7L), anyString())).thenReturn(Optional.of(plan));
        when(taskRepository.findByPlanIdAndUserId(8L, 7L)).thenReturn(Optional.of(task));

        var result = service.prepare("wx-user", 1, new BigDecimal("200"), "不吃辣",
                "2026-08-03", "20:00", false);

        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(result.withinBudget()).isTrue();
        assertThat(result.weeklyPlanId()).isEqualTo(8L);
        verify(menuService, org.mockito.Mockito.never()).generate(any(), anyInt(), any(), any(), any());
    }

    /** 预算变化必须生成新计划，不能复用旧计划；参数指纹键随预算变化。 */
    @Test
    void prepareUsesDifferentKeysForDifferentBudgets() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        PantryService pantryService = mock(PantryService.class);
        WeeklyPlanRepository planRepository = mock(WeeklyPlanRepository.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyMenuGenerationService menuService = mock(WeeklyMenuGenerationService.class);
        ExecutorService executor = mock(ExecutorService.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, pantryService, planRepository, taskRepository,
                null, null, null, null, menuService, executor);
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        when(planRepository.findByUniqueKey(eq(7L), anyString())).thenReturn(Optional.empty());
        when(pantryService.listByDatabaseUserId(7L)).thenReturn(PantryResult.list(List.of()));
        List<WeeklyDayPlan> days = IntStream.range(0, 7)
                .mapToObj(index -> new WeeklyDayPlan(
                        LocalDate.of(2026, 8, 3).plusDays(index), List.of(), null, null))
                .toList();
        when(menuService.generate(any(), anyInt(), any(), any(), any()))
                .thenReturn(WeeklyMenuGenerationResult.success(days));
        when(planRepository.insert(anyLong(), anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), any(), anyString())).thenReturn(
                new WeeklyPlanRecord(9L, 7L, "2026-08-03", "{}", "{}", "[]", "[]", "{}",
                        null, "new-key", null, null, null));
        when(taskRepository.insert(anyLong(), anyLong(), anyString(), anyString(), anyString()))
                .thenReturn(new WeeklyPublishTaskRecord(
                        3L, 7L, 9L, "AWAITING_CONFIRMATION", "20:00", "Asia/Shanghai",
                        "new-key", "", null, null));

        service.prepare("wx-user", 1, new BigDecimal("200"), "不吃辣",
                "2026-08-03", "20:00", false);
        service.prepare("wx-user", 1, new BigDecimal("300"), "不吃辣",
                "2026-08-03", "20:00", false);

        org.mockito.ArgumentCaptor<String> keyCaptor =
                org.mockito.ArgumentCaptor.forClass(String.class);
        verify(planRepository, org.mockito.Mockito.times(2)).insert(anyLong(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString(), any(), keyCaptor.capture());
        List<String> keys = keyCaptor.getAllValues();
        assertThat(keys).hasSize(2);
        assertThat(keys.get(0)).isNotEqualTo(keys.get(1));
    }

    /** 待确认任务取消后标记为 CANCELLED。 */
    @Test
    void cancelMarksAwaitingTaskCancelled() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, mock(PantryService.class),
                mock(WeeklyPlanRepository.class), taskRepository,
                null, null, null, null, mock(WeeklyMenuGenerationService.class),
                mock(ExecutorService.class));
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        WeeklyPublishTaskRecord pending = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "AWAITING_CONFIRMATION", "20:00", "Asia/Shanghai",
                "key", "", null, null);
        when(taskRepository.findByPlanIdAndUserId(8L, 7L)).thenReturn(Optional.of(pending));

        var result = service.cancel("wx-user", 8L);

        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(result.errorMessage()).contains("已取消");
        verify(taskRepository).updateStatus(2L, "CANCELLED", "用户取消周计划发布");
    }

    /** 后台运行中任务取消后标记为 CANCELLED。 */
    @Test
    void cancelMarksPreparingTaskCancelled() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, mock(PantryService.class), mock(WeeklyPlanRepository.class),
                taskRepository, null, null, null, null,
                mock(WeeklyMenuGenerationService.class), mock(ExecutorService.class));
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        WeeklyPublishTaskRecord preparing = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "PREPARING", "20:00", "Asia/Shanghai",
                "key", "", null, null);
        when(taskRepository.findByPlanIdAndUserId(8L, 7L)).thenReturn(Optional.of(preparing));

        var result = service.cancel("wx-user", 8L);

        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("CANCELLED");
        verify(taskRepository).updateStatus(2L, "CANCELLED", "用户取消周计划发布");
    }

    /** 已排定发布的任务不能撤销，返回明确错误。 */
    @Test
    void cancelScheduledTaskIsRejected() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, mock(PantryService.class), mock(WeeklyPlanRepository.class),
                taskRepository, null, null, null, null,
                mock(WeeklyMenuGenerationService.class), mock(ExecutorService.class));
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        WeeklyPublishTaskRecord scheduled = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "SCHEDULED", "20:00", "Asia/Shanghai",
                "key", "", null, null);
        when(taskRepository.findByPlanIdAndUserId(8L, 7L)).thenReturn(Optional.of(scheduled));

        var result = service.cancel("wx-user", 8L);

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("WEEKLY_TASK_ALREADY_SCHEDULED");
        verify(taskRepository, org.mockito.Mockito.never())
                .updateStatus(anyLong(), anyString(), anyString());
    }

    /** 未传计划编号时回退到最近一条待确认/运行中任务。 */
    @Test
    void cancelWithoutPlanIdFallsBackToLatestPending() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, mock(PantryService.class), mock(WeeklyPlanRepository.class),
                taskRepository, null, null, null, null,
                mock(WeeklyMenuGenerationService.class), mock(ExecutorService.class));
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        WeeklyPublishTaskRecord pending = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "PREPARING", "20:00", "Asia/Shanghai",
                "key", "", null, null);
        when(taskRepository.findLatestPending(7L)).thenReturn(Optional.of(pending));

        var result = service.cancel("wx-user", null);

        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("CANCELLED");
        verify(taskRepository).updateStatus(2L, "CANCELLED", "用户取消周计划发布");
    }

    /** 后台循环发现任务已取消时立即停止，不生成内容、不更新为 SCHEDULED。 */
    @Test
    void runPublishTaskStopsWhenCancelled() {
        BotUserResolver userResolver = mock(BotUserResolver.class);
        WeeklyPlanRepository planRepository = mock(WeeklyPlanRepository.class);
        WeeklyPublishTaskRepository taskRepository = mock(WeeklyPublishTaskRepository.class);
        DailyContentService dailyContentService = mock(DailyContentService.class);
        WeeklyProgressNotificationService notificationService =
                mock(WeeklyProgressNotificationService.class);
        WeeklyHealthPublishingService service = new WeeklyHealthPublishingService(
                userResolver, mock(PantryService.class), planRepository, taskRepository,
                dailyContentService, null, null, notificationService,
                mock(WeeklyMenuGenerationService.class), mock(ExecutorService.class));
        when(userResolver.requireDatabaseUserId("wx-user")).thenReturn(7L);
        WeeklyPublishTaskRecord cancelled = new WeeklyPublishTaskRecord(
                2L, 7L, 8L, "CANCELLED", "20:00", "Asia/Shanghai",
                "key", "", null, null);
        when(taskRepository.findByIdAndUserId(2L, 7L)).thenReturn(Optional.of(cancelled));
        WeeklyPlanRecord plan = new WeeklyPlanRecord(
                8L, 7L, "2026-08-03", "{}", "{}", "[]", "[]", "{}",
                null, "key", null, null, null);
        when(planRepository.findByIdAndUserId(8L, 7L)).thenReturn(Optional.of(plan));

        service.runPublishTask("wx-user", 2L, "20:00");

        verify(dailyContentService, org.mockito.Mockito.never()).generateDailyContent(any());
        verify(taskRepository, org.mockito.Mockito.never())
                .updateStatus(eq(2L), eq("SCHEDULED"), anyString());
        verify(notificationService).sendOrQueue(eq("wx-user"), eq(2L), contains("已取消"));
    }
}
