package com.example.ilinkbot.tool;

import com.example.ilinkbot.service.reminder.ReminderService;
import com.example.ilinkbot.model.reminder.ReminderListResp;
import com.example.ilinkbot.model.reminder.ReminderRequest;
import com.example.ilinkbot.model.reminder.ReminderResp;
import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.service.date.DateService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Component
@RequiredArgsConstructor
public class ReminderTool {
    private final DateTool dateTool;
    private final DateService dateService;
    private final ReminderService reminderService = ReminderService.getInstance();
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ISO_FULL = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    @Tool(name = "create_reminder", description = "创建生活提醒。创建提醒属于写操作，必须等待用户确认方案后再执行。remindAt支持：今天、3分钟后、2小时后、下周一、2026-07-22，内部自动转为带时分秒时区ISO格式：2026-07-27T15:22:30+08:00")
    public ReminderResp createReminder(ReminderRequest request, ToolContext context) {
        String userId = context.getContext().get("userId").toString();
        System.out.printf("[Tool create_reminder] userId=%s, rawRemindExpr=%s%n", userId, request.getRemindAt());
        if (request.getTitle() == null || request.getTitle().isBlank()) {
            return ReminderResp.fail("title不能为空");
        }
        if (request.getRemindAt() == null || request.getRemindAt().isBlank()) {
            return ReminderResp.fail("remindAt时间不能为空");
        }
        DateResult dateResult = dateTool.resolveDate(request.getRemindAt());
        if (!dateResult.success()) {
            return ReminderResp.fail("时间解析失败：" + dateResult.errorMessage());
        }
        // 重新计算完整带时分秒的ZonedDateTime
        String expr = request.getRemindAt();
        LocalDateTime targetLocal;
        if (expr.contains("分钟后") || expr.contains("小时后")) {
            // 时分偏移：基于当前时间偏移
            targetLocal = LocalDateTime.now(ZONE);
            if (expr.contains("分钟后")) {
                long m = Long.parseLong(expr.replace("分钟后", ""));
                targetLocal = targetLocal.plusMinutes(m);
            } else {
                long h = Long.parseLong(expr.replace("小时后", ""));
                targetLocal = targetLocal.plusHours(h);
            }
        } else {
            // 日期类：当天0点
            targetLocal = LocalDateTime.parse(dateResult.date() + "T00:00:00");
        }
        String standardRemindAt = targetLocal.atZone(ZONE).format(ISO_FULL);
        String rid = reminderService.createReminder(userId, request.getTitle(), standardRemindAt, request.getContent());
        if (rid != null) {
            return ReminderResp.ok(rid);
        } else {
            return ReminderResp.fail("数据库创建提醒失败");
        }
    }

    @Tool(name = "cancel_reminder", description = "根据提醒唯一ID取消已创建的提醒，传入reminderId")
    public ReminderResp cancelReminder(String reminderId, ToolContext context) {
        String userId = context.getContext().get("userId").toString();
        System.out.printf("[Tool cancel_reminder] userId=%s, reminderId=%s%n", userId, reminderId);
        if (reminderId == null || reminderId.isBlank()) {
            return ReminderResp.fail("reminderId不能为空");
        }
        boolean ok = reminderService.cancelReminder(reminderId);
        if (ok) {
            return ReminderResp.ok(reminderId);
        } else {
            return ReminderResp.fail("未找到对应提醒或取消失败");
        }
    }

    @Tool(name = "list_reminders", description = "查询当前用户所有有效的未取消、未推送提醒，不需要传入参数")
    public ReminderListResp listReminders(ToolContext context) {
        String userId = context.getContext().get("userId").toString();
        System.out.printf("[Tool list_reminders] userId=%s%n", userId);
        var records = reminderService.listActiveReminders();
        var items = records.stream()
                // 1. 当前用户
                .filter(r -> userId.equals(r.userId))
                // 2. 未推送（核心：已推送notified=1直接过滤）
                .filter(r -> r.notified == 0)
                .peek(r -> System.out.printf("[提醒过滤] rid=%s notified=%d%n", r.id, r.notified))
                .map(ReminderListResp.ReminderItem::fromRecord)
                .toList();
        return ReminderListResp.ok(items);
    }
}
