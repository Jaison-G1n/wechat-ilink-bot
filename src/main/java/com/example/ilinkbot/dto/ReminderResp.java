package com.example.ilinkbot.dto;

public class ReminderResp {
    private boolean success;
    private String reminderId;
    private String message;

    public static ReminderResp ok(String rid) {
        ReminderResp resp = new ReminderResp();
        resp.success = true;
        resp.reminderId = rid;
        resp.message = "操作成功";
        return resp;
    }
    public static ReminderResp fail(String msg) {
        ReminderResp resp = new ReminderResp();
        resp.success = false;
        resp.message = msg;
        return resp;
    }

    // getter setter
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getReminderId() { return reminderId; }
    public void setReminderId(String reminderId) { this.reminderId = reminderId; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
