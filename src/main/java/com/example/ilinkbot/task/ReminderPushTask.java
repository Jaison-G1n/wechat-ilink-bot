package com.example.ilinkbot.task;

import com.example.ilinkbot.bot.WechatBotService;
import com.example.ilinkbot.service.date.DateService;
import com.example.ilinkbot.service.reminder.ReminderService;
import com.github.wechat.ilink.sdk.ILinkClient;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ReminderPushTask {
    private final ReminderService reminderService = ReminderService.getInstance();
    private final DateService dateService;

    @Autowired
    private ILinkClient  client ;

    // 每分钟执行一次，扫描到期未推送提醒
    @Scheduled(fixedRate = 60000)
    public void scanAndPushExpiredReminder() {


        if (client == null) {
            System.out.println("[定时推送] 机器人未登录，跳过本次扫描");
            return;
        }
        List<ReminderService.ReminderRecord> allWaitList = reminderService.listExpiredUnNotifiedReminders();
        if (allWaitList.isEmpty()) {
            return;
        }
        // 获取当前标准上海时区时间，复用DateService时区规则
        ZonedDateTime now = ZonedDateTime.now(dateService.DEFAULT_ZONE);
        DateTimeFormatter formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
        List<ReminderService.ReminderRecord> expiredList = new ArrayList<>();
        for (ReminderService.ReminderRecord record : allWaitList) {
            try {
                // 解析带时区的提醒时间（与创建提醒时存储格式完全统一）
                ZonedDateTime remindTime = ZonedDateTime.parse(record.remindAt, formatter);
                // 当前时间 >= 提醒时间则推送
                if (!now.isBefore(remindTime)) {
                    expiredList.add(record);
                }
            } catch (Exception e) {
                System.err.println("时间解析失败 rid=" + record.id + " time=" + record.remindAt + " err:" + e.getMessage());
            }
        }
        if(expiredList.isEmpty()){
            return;
        }
        System.out.printf("[定时推送] 检测到%d条到期待推送提醒%n", expiredList.size());
        for (ReminderService.ReminderRecord record : expiredList) {
            String pushContent = String.format("⏰【提醒到期】%s\n设定时间：%s\n内容：%s",
                    record.title, record.remindAt, record.content);
            try {
                client.sendText(record.userId, pushContent);
                reminderService.markNotified(record.id);
                System.out.printf("[定时推送] 成功推送提醒 userId=%s rid=%s%n", record.userId, record.id);
            } catch (IOException e) {
                System.err.printf("[定时推送] 推送失败 userId=%s rid=%s err=%s%n",
                        record.userId, record.id, e.getMessage());
            }
        }
    }
}
