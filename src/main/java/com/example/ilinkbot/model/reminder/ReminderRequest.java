package com.example.ilinkbot.model.reminder;

public class ReminderRequest {
    private String title;
    private String remindAt;
    private String content;
    private String recurrence;
    private String repeatTime;
    private Integer repeatWeekday;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getRemindAt() { return remindAt; }
    public void setRemindAt(String remindAt) { this.remindAt = remindAt; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getRecurrence() { return recurrence; }
    public void setRecurrence(String recurrence) { this.recurrence = recurrence; }
    public String getRepeatTime() { return repeatTime; }
    public void setRepeatTime(String repeatTime) { this.repeatTime = repeatTime; }
    public Integer getRepeatWeekday() { return repeatWeekday; }
    public void setRepeatWeekday(Integer repeatWeekday) { this.repeatWeekday = repeatWeekday; }
}
