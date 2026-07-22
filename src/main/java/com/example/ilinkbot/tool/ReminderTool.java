package com.example.ilinkbot.tool;

import com.example.ilinkbot.db.model.ReminderDBHelper;
import com.example.ilinkbot.dto.ReminderListResp;
import com.example.ilinkbot.dto.ReminderRequest;
import com.example.ilinkbot.dto.ReminderResp;
import com.alibaba.fastjson2.JSON;
import java.util.List;

/**
 * ReminderTool：创建、查询、取消生活提醒
 * 对外三个方法：
 * createReminder 创建提醒
 * cancelReminder 取消提醒
 * listReminders 查询提醒
 */
public class ReminderTool {

    private final ReminderDBHelper dbHelper = ReminderDBHelper.getInstance();

    /**
     * create_reminder
     * @param req 请求对象
     * @return ReminderResp
     */
    public ReminderResp createReminder(ReminderRequest req) {
        // 参数简单校验
        if (req.getTitle() == null || req.getTitle().isBlank()) {
            return ReminderResp.fail("title不能为空");
        }
        if (req.getRemindAt() == null || req.getRemindAt().isBlank()) {
            return ReminderResp.fail("remindAt不能为空");
        }
        String rid = dbHelper.createReminder(req.getTitle(), req.getRemindAt(), req.getContent());
        if (rid != null) {
            return ReminderResp.ok(rid);
        } else {
            return ReminderResp.fail("数据库创建提醒失败");
        }
    }

    /**
     * cancel_reminder
     * @param reminderId 提醒id
     * @return ReminderResp
     */
    public ReminderResp cancelReminder(String reminderId) {
        if (reminderId == null || reminderId.isBlank()) {
            return ReminderResp.fail("reminderId不能为空");
        }
        boolean ok = dbHelper.cancelReminder(reminderId);
        if (ok) {
            return ReminderResp.ok(reminderId);
        } else {
            return ReminderResp.fail("未找到对应提醒或取消失败");
        }
    }

    /**
     * list_reminders 查询所有有效提醒
     */
    public ReminderListResp listReminders() {
        List<ReminderDBHelper.ReminderRecord> records = dbHelper.listActiveReminders();
        List<ReminderListResp.ReminderItem> items = records.stream()
                .map(ReminderListResp.ReminderItem::fromRecord)
                .toList();
        return ReminderListResp.ok(items);
    }

    // ============ 示例调用方式（单元测试可以直接使用） ============
    public static void main(String[] args) {
        ReminderTool tool = new ReminderTool();
        // 1. 创建提醒示例
        ReminderRequest req = new ReminderRequest();
        req.setTitle("购买晚餐食材");
        req.setRemindAt("2026-07-22T18:00:00+08:00");
        req.setContent("采购晚餐食材");
        ReminderResp createResp = tool.createReminder(req);
        System.out.println("创建结果：" + JSON.toJSONString(createResp));

        // 2. 查询列表
        ReminderListResp listResp = tool.listReminders();
        System.out.println("列表：" + JSON.toJSONString(listResp));

        // 3. 取消提醒
        if(createResp.isSuccess()){
            ReminderResp cancelResp = tool.cancelReminder(createResp.getReminderId());
            System.out.println("取消结果：" + JSON.toJSONString(cancelResp));
        }
    }
}
