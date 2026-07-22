package com.example.ilinkbot.dto;

/**
 * create_reminder 请求DTO
 {
 "title": "购买晚餐食材",
 "remindAt": "2026-07-22T18:00:00+08:00",
 "content": "购买猪肉、青椒、鸡翅和可乐"
 }
 */
public class ReminderRequest {
    private String title;
    private String remindAt;
    private String content;

    // getter setter
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getRemindAt() { return remindAt; }
    public void setRemindAt(String remindAt) { this.remindAt = remindAt; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
