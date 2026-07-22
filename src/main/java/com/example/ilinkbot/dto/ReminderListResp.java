package com.example.ilinkbot.dto;


import com.example.ilinkbot.db.model.ReminderDBHelper;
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
        private String content;

        public static ReminderItem fromRecord(ReminderDBHelper.ReminderRecord rec) {
            ReminderItem item = new ReminderItem();
            item.id = rec.id;
            item.title = rec.title;
            item.remindAt = rec.remindAt;
            item.content = rec.content;
            return item;
        }

        // getter setter
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getRemindAt() { return remindAt; }
        public void setRemindAt(String remindAt) { this.remindAt = remindAt; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
    }

    // getter setter
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public List<ReminderItem> getItems() { return items; }
    public void setItems(List<ReminderItem> items) { this.items = items; }
}
