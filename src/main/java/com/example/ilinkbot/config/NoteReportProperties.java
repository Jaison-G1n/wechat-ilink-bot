package com.example.ilinkbot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 小红书笔记数据报告（日报/周报）推送配置。 */
@Data
@ConfigurationProperties(prefix = "note-report")
public class NoteReportProperties {

    private boolean enabled = true;

    /** 定时推送 cron，默认每天 09:00（Asia/Shanghai）。 */
    private String cron = "0 0 9 * * *";

    /** 默认统计窗口天数。 */
    private int days = 7;

    /** 报告里列出增长最快的前 N 篇。 */
    private int topNotes = 5;

    /** 刷新数据时最多拉取的笔记数。 */
    private int fetchLimit = 50;
}
