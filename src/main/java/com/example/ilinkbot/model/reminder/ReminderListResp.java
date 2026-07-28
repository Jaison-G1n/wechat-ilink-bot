package com.example.ilinkbot.model.reminder;

import com.example.ilinkbot.db.model.ReminderRecord;
import java.util.List;

public class ReminderListResp {
    private boolean success;
    private String message;
    private List<ReminderItem> items;

    public static ReminderListResp ok(List<ReminderItem> items) {
        ReminderListResp resp = new ReminderListResp();
        resp.success = true;
        resp.message = "查询成功";
        resp.items = items;
        return resp;
    }

    public static class ReminderItem {
        private String id;
        private String title;
        private String remindAt;
        private String nextRunAt;
        private String content;
        private String recurrence;

        public static ReminderItem fromRecord(ReminderRecord rec) {
            ReminderItem item = new ReminderItem();
            item.id = rec.id();
            item.title = rec.title();
            item.remindAt = rec.remindAt().toString();
            item.nextRunAt = rec.nextRunAt() == null ? null : rec.nextRunAt().toString();
            item.content = rec.content();
            item.recurrence = rec.recurrenceType().name();
            return item;
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getRemindAt() { return remindAt; }
        public void setRemindAt(String remindAt) { this.remindAt = remindAt; }
        public String getNextRunAt() { return nextRunAt; }
        public void setNextRunAt(String nextRunAt) { this.nextRunAt = nextRunAt; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public String getRecurrence() { return recurrence; }
        public void setRecurrence(String recurrence) { this.recurrence = recurrence; }
    }

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public List<ReminderItem> getItems() { return items; }
    public void setItems(List<ReminderItem> items) { this.items = items; }
}
