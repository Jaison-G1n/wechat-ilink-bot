package com.example.ilinkbot.scheduler;

import com.example.ilinkbot.config.NoteReportProperties;
import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.repository.BotUserRepository;
import com.example.ilinkbot.model.blogger.NoteMetricsReport;
import com.example.ilinkbot.service.analytics.NoteMetricsReportService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 定时把小红书笔记数据报告推送到微信（默认每天 09:00，可配置 cron）。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "note-report.enabled", havingValue = "true", matchIfMissing = true)
public class NoteMetricsReportScheduler {

    private final NoteReportProperties properties;
    private final BotUserRepository botUserRepository;
    private final NoteMetricsReportService reportService;
    private final WechatInteractionService wechatInteractionService;

    @Scheduled(cron = "${note-report.cron:0 0 9 * * *}", zone = "Asia/Shanghai")
    public void pushDailyReport() {
        for (BotUserRecord user : botUserRepository.findAll()) {
            try {
                NoteMetricsReport report = reportService.buildReport(user.ilinkUserId(), properties.getDays());
                if (report.success() && report.noteCount() > 0 && StringUtils.hasText(report.text())) {
                    wechatInteractionService.sendText(user.ilinkUserId(), report.text());
                    reportService.saveReport(user.ilinkUserId(), report);
                    log.info("笔记数据报告已推送 userHash={} noteCount={}",
                            mask(user.ilinkUserId()), report.noteCount());
                }
            } catch (RuntimeException exception) {
                log.warn("笔记数据报告推送失败 userHash={} 原因={}",
                        mask(user.ilinkUserId()), exception.getMessage());
            }
        }
    }

    private String mask(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        int length = value.length();
        if (length <= 4) {
            return "****";
        }
        return value.substring(0, 2) + "****" + value.substring(length - 2);
    }
}
