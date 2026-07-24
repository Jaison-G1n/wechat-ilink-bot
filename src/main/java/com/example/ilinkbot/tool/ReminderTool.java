package com.example.ilinkbot.tool;

import com.example.ilinkbot.service.reminder.ReminderService;
import com.example.ilinkbot.model.reminder.ReminderListResp;
import com.example.ilinkbot.model.reminder.ReminderRequest;
import com.example.ilinkbot.model.reminder.ReminderResp;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ReminderTool {

    private final ReminderService reminderService = ReminderService.getInstance();

    /**
     * 创建生活提醒
     * @param request 创建提醒参数（由大模型填充）
     * @param context 可信上下文，内置userId，模型不可见
     */
    @Tool(name = "create_reminder", description = "创建生活提醒。创建提醒属于写操作，必须等待用户确认方案后再执行。入参包含标题、提醒时间、内容。remindAt使用ISO格式：2026-07-22T18:00:00+08:00")
    public ReminderResp createReminder(ReminderRequest request, ToolContext context) {
        String userId = context.getContext().get("userId").toString();
        System.out.printf("[Tool create_reminder] userId=%s%n", userId);

        if (request.getTitle() == null || request.getTitle().isBlank()) {
            return ReminderResp.fail("title不能为空");
        }
        if (request.getRemindAt() == null || request.getRemindAt().isBlank()) {
            return ReminderResp.fail("remindAt不能为空");
        }
        String rid = reminderService.createReminder(request.getTitle(), request.getRemindAt(), request.getContent());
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

    @Tool(name = "list_reminders", description = "查询当前用户所有有效的未取消提醒，不需要传入参数")
    public ReminderListResp listReminders(ToolContext context) {
        String userId = context.getContext().get("userId").toString();
        System.out.printf("[Tool list_reminders] userId=%s%n", userId);

        var records = reminderService.listActiveReminders();
        var items = records.stream()
                .map(ReminderListResp.ReminderItem::fromRecord)
                .toList();
        return ReminderListResp.ok(items);
    }
}