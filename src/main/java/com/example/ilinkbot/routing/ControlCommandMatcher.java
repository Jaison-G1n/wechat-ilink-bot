package com.example.ilinkbot.routing;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 本地控制指令识别：确认/取消/暂停/继续/返回/重新开始/查看任务。不调用模型。 */
@Component
public class ControlCommandMatcher {

    /** 句中显式确认短语（如“能不能修好啊确认记录运动”），必须跟实际动作动词。 */
    private static final Pattern EXPLICIT_CONFIRM_PHRASE = Pattern.compile(
            "(?:我)?(确认|确定|同意)(记录|修改|更新|发布|取消|执行|保存|写入|提交|开始|启动|退出|删除|生成|重新)[^，。！？!?\\s]{0,10}");

    public ControlCommand match(String text) {
        if (!StringUtils.hasText(text)) {
            return ControlCommand.none();
        }
        String value = text.trim();
        String normalized = value.toLowerCase(Locale.ROOT);
        // “确认这个计划/确认计划”是对刚生成计划的采纳意图，不是消费待确认的高风险操作，
        // 交给规则路由进入 SAVE_DAILY_PLAN；否则会被句首“确认”误判为 CONFIRM。
        if (isPlanAcceptance(value)) {
            return ControlCommand.none();
        }
        if (isExplicitConfirm(value)) {
            return new ControlCommand(ControlCommandType.CONFIRM, actionKeyword(value));
        }
        if (containsAny(value, "取消", "算了", "不做了", "不用了", "放弃", "撤销")) {
            return new ControlCommand(ControlCommandType.CANCEL, null);
        }
        if (containsAny(value, "暂停", "先等一下", "先等等", "稍等")) {
            return new ControlCommand(ControlCommandType.PAUSE, null);
        }
        if (containsAny(value, "继续刚才", "继续任务", "接着来", "恢复任务", "恢复刚才")) {
            return new ControlCommand(ControlCommandType.RESUME, null);
        }
        if (containsAny(value, "重新开始", "重来", "重新规划")) {
            return new ControlCommand(ControlCommandType.RESTART, null);
        }
        if (containsAny(value, "查看当前任务", "现在到哪了", "进行到哪了", "当前进度", "查看进度", "当前任务")) {
            return new ControlCommand(ControlCommandType.STATUS, null);
        }
        // “好/可以/行”等模糊确认单独不构成高险确认，交由上层按当前上下文处理
        return ControlCommand.none();
    }

    private boolean isPlanAcceptance(String value) {
        return (value.startsWith("确认") || value.startsWith("我确认"))
                && (value.contains("这个计划") || value.contains("计划设为目标") || value.contains("确认计划"));
    }

    private boolean isExplicitConfirm(String value) {
        // 句首的“确认/我确认/确定/同意”保持原语义（含“同意”单独出现）。
        if (value.startsWith("确认") || value.startsWith("我确认")
                || value.startsWith("确定") || value.startsWith("同意")) {
            return true;
        }
        // 支持“确认记录运动”等显式短语出现在句中，避免用户带情绪的消息被误判为普通聊天。
        return EXPLICIT_CONFIRM_PHRASE.matcher(value).find();
    }

    private String actionKeyword(String value) {
        String keyword = value.replaceFirst("^(我)?(确认|确定|同意)(是|一下|这个|操作)?", "");
        keyword = keyword.replaceAll("[\\.。！!？?\\s]+$", "");
        if (StringUtils.hasText(keyword)) {
            return keyword.trim();
        }
        Matcher matcher = EXPLICIT_CONFIRM_PHRASE.matcher(value);
        String found = null;
        while (matcher.find()) {
            found = matcher.group(2) + matcher.group(3);
        }
        return found;
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }
}
