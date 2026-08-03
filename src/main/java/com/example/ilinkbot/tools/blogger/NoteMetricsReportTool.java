package com.example.ilinkbot.tools.blogger;

import com.example.ilinkbot.model.blogger.NoteMetricsReport;
import com.example.ilinkbot.service.analytics.NoteMetricsReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露"生成小红书笔记数据报告"工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NoteMetricsReportTool {

    public static final String REPORT_NAME = "generate_note_metrics_report";

    private final NoteMetricsReportService service;

    @Tool(name = REPORT_NAME, description = "生成当前用户的小红书笔记数据报告：先刷新笔记互动数据（点赞/收藏/评论/分享），再汇总近N天变化和增长最快的笔记，返回报告文本。只读查询，不发布、不修改任何小红书内容。")
    public NoteMetricsReport generate(
            @ToolParam(required = false, description = "统计窗口天数，默认7，最大90") Integer days,
            ToolContext context) {
        try {
            return service.buildReport(userId(context), days);
        } catch (RuntimeException exception) {
            log.warn("笔记数据报告工具调用失败 exceptionType={}", exception.getClass().getSimpleName());
            return NoteMetricsReport.failure("NOTE_REPORT_TOOL_ERROR", "数据报告生成失败");
        }
    }

    private String userId(ToolContext context) {
        Object value = context == null || context.getContext() == null
                ? null : context.getContext().get("userId");
        return value == null ? null : value.toString();
    }
}
