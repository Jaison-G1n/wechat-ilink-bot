package com.example.ilinkbot.routing;

import java.util.Locale;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 本地控制指令识别：确认/取消/暂停/继续/返回/重新开始/查看任务。不调用模型。 */
@Component
public class ControlCommandMatcher {

    public ControlCommand match(String text) {
        if (!StringUtils.hasText(text)) {
            return ControlCommand.none();
        }
        String value = text.trim();
        String normalized = value.toLowerCase(Locale.ROOT);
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

    private boolean isExplicitConfirm(String value) {
        return value.startsWith("确认") || value.startsWith("我确认") || value.startsWith("确定")
                || value.startsWith("同意") || value.startsWith("是的，确认") || value.startsWith("是，确认")
                || value.matches("^(确认|我确认|确定|同意).*");
    }

    private String actionKeyword(String value) {
        String keyword = value.replaceFirst("^(我)?(确认|确定|同意)(是|一下|这个|操作)?", "");
        keyword = keyword.replaceAll("[\\.。！!？?\\s]+$", "");
        return StringUtils.hasText(keyword) ? keyword.trim() : null;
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
