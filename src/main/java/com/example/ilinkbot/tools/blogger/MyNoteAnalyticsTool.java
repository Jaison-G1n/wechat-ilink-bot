package com.example.ilinkbot.tools.blogger;

import com.example.ilinkbot.model.blogger.MyNoteTrafficResult;
import com.example.ilinkbot.service.analytics.MyNoteMetricsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露"查询我的小红书笔记互动数据"工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MyNoteAnalyticsTool {

    public static final String QUERY_NAME = "query_my_note_traffic";

    private final MyNoteMetricsService service;

    @Tool(name = QUERY_NAME, description = "查询当前用户自己发布的小红书笔记的互动数据（点赞/收藏/评论/分享），返回最近若干篇笔记的统计。只读查询，不发布、不修改任何小红书内容。")
    public MyNoteTrafficResult query(
            @ToolParam(required = false, description = "返回笔记数量上限，默认10，最大30") Integer limit,
            ToolContext context) {
        try {
            return service.queryMyNoteMetrics(userId(context), limit);
        } catch (RuntimeException exception) {
            log.warn("我的笔记数据工具调用失败 exceptionType={}", exception.getClass().getSimpleName());
            return MyNoteTrafficResult.failure("MY_NOTE_TRAFFIC_TOOL_ERROR", "我的笔记数据查询失败");
        }
    }

    private String userId(ToolContext context) {
        Object value = context == null || context.getContext() == null
                ? null : context.getContext().get("userId");
        return value == null ? null : value.toString();
    }
}
