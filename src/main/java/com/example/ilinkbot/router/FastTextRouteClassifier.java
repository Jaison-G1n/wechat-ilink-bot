package com.example.ilinkbot.router;

import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class FastTextRouteClassifier {

    public FastTextRoute classify(String text) {
        if (!StringUtils.hasText(text)) {
            return FastTextRoute.PLAIN_CHAT;
        }
        String normalized = text.trim().toLowerCase(java.util.Locale.ROOT);
        if (isExplicitToolRequest(normalized)) {
            return FastTextRoute.TOOL_AGENT;
        }
        if (isAmbiguousCapabilityRequest(normalized)) {
            return FastTextRoute.SEMANTIC_FALLBACK;
        }
        return FastTextRoute.PLAIN_CHAT;
    }

    private boolean isExplicitToolRequest(String text) {
        if (containsAny(text, "测试笔记", "单篇笔记", "测试发布")
                || (containsAny(text, "测试") && containsAny(text, "发", "发布", "笔记"))
                || (containsAny(text, "笔记", "小红书") && containsAny(text, "发", "发布"))) {
            return true;
        }
        if (containsAny(text, "笔记数据", "笔记流量", "流量数据", "笔记分析", "账号数据",
                "数据报告", "笔记报告", "数据日报", "数据周报")) {
            return true;
        }
        if ((containsAny(text, "一周", "周计划")
                && containsAny(text, "菜单", "菜谱", "发布", "小红书"))) {
            return true;
        }
        if (containsAny(text, "调整菜单", "修改菜单", "换一版菜单", "重新生成菜单")
                || (text.contains("周") && containsAny(text, "换成", "改成", "替换"))) {
            return true;
        }
        // Short replies such as “可以” are commonly sent immediately after the
        // bot presents a publishing preview. They must reach the tool-capable
        // agent so it can inspect the conversation and confirm the pending task.
        if (isShortApproval(text)) {
            return true;
        }
        return containsAny(text, "一周菜单", "一周菜谱", "周计划", "小红书", "定时发布", "确认", "同意发布", "取消周计划", "周计划状态",
                "测试笔记", "单篇笔记", "测试发布", "立即发布")
                || containsAny(text, "天气", "气温", "温度", "下雨", "降温", "空气质量")
                || containsAny(text, "今天几号", "现在几点", "当前时间", "星期几", "周几", "日期计算", "节假日")
                || containsAny(text, "提醒", "闹钟", "定时")
                || containsAny(text, "健康档案", "我的身高", "我的体重", "修改体重", "更新身高", "健康目标")
                || containsAny(text, "冰箱", "库存")
                || containsAny(text, "营养", "总热量", "蛋白质", "膳食纤维", "采购清单", "采购价格", "预算估价")
                || containsAny(text, "运动消耗", "运动计划", "训练计划", "运动记录")
                || isCompletedActivityRequest(text);
    }

    private boolean isShortApproval(String text) {
        return Set.of("可以", "可以的", "好的", "好呀", "好", "行", "行的", "没问题", "同意", "开始吧", "继续")
                .contains(text);
    }

    private boolean isCompletedActivityRequest(String text) {
        return containsAny(text, "记录", "记下", "保存")
                && containsAny(text, "跑步", "走路", "骑行", "游泳", "运动", "训练", "健身");
    }

    private boolean isAmbiguousCapabilityRequest(String text) {
        return containsAny(text,
                "生成", "制作", "导出", "转成", "转换", "整理成",
                "读一下", "念一下", "朗读", "语音", "音频",
                "图片", "画一", "文件", "文档", "表格",
                "word", "excel", "pdf", "markdown",
                "菜谱", "做法", "怎么做", "吃什么");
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
