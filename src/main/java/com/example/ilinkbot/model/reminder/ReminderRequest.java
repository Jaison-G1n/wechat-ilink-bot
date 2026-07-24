package com.example.ilinkbot.model.reminder;

public class ReminderRequest {
    private String title;
    private String remindAt;
    private String content;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getRemindAt() { return remindAt; }
    public void setRemindAt(String remindAt) { this.remindAt = remindAt; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}