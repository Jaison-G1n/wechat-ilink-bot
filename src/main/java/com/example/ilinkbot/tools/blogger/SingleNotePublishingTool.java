package com.example.ilinkbot.tools.blogger;

import com.example.ilinkbot.model.blogger.SingleNoteWorkflowResult;
import com.example.ilinkbot.service.blogger.SingleNotePublishingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露单篇小红书测试笔记的准备、确认和状态查询工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SingleNotePublishingTool {

    public static final String PREPARE_NAME = "prepare_test_xiaohongshu_note";
    public static final String CONFIRM_NAME = "confirm_test_xiaohongshu_publish";
    public static final String STATUS_NAME = "get_test_xiaohongshu_status";

    private final SingleNotePublishingService service;

    @Tool(name = PREPARE_NAME, description = "生成一篇用于联调的小红书测试笔记和配图，返回预览但绝不发布。用户明确要求立即测试发布时也必须先调用本工具，等待用户看到预览后再确认。")
    public SingleNoteWorkflowResult prepare(
            @ToolParam(description = "测试笔记主题，例如：今天的减脂早餐") String topic,
            ToolContext context) {
        try {
            return service.prepare(userId(context), topic);
        } catch (RuntimeException exception) {
            log.warn("单篇测试笔记工具准备失败 exceptionType={}", exception.getClass().getSimpleName());
            return SingleNoteWorkflowResult.failure("PREPARE_TEST_NOTE", "TEST_NOTE_TOOL_ERROR", "测试笔记准备失败");
        }
    }

    @Tool(name = CONFIRM_NAME, description = "只有用户明确回复确认立即发布、确认发布或同意发布时才能调用；confirmed=false 时绝不调用小红书 MCP。图片尚未完成时返回等待状态，不要声称已经发布。")
    public SingleNoteWorkflowResult confirm(
            @ToolParam(required = false, description = "准备结果中的 draftId；省略时使用当前用户最近一篇测试笔记") Long draftId,
            @ToolParam(description = "用户是否明确确认发布") Boolean confirmed,
            ToolContext context) {
        try {
            return service.confirm(userId(context), draftId, confirmed);
        } catch (RuntimeException exception) {
            log.warn("单篇测试笔记工具确认失败 exceptionType={}", exception.getClass().getSimpleName());
            return SingleNoteWorkflowResult.failure("CONFIRM_TEST_NOTE", "TEST_NOTE_TOOL_ERROR", "测试笔记发布失败");
        }
    }

    @Tool(name = STATUS_NAME, description = "查询当前用户最近一篇测试笔记的草稿状态和已生成图片数量，不执行发布。")
    public SingleNoteWorkflowResult status(
            @ToolParam(required = false, description = "测试草稿 draftId；省略时查询最近一篇") Long draftId,
            ToolContext context) {
        try {
            return service.status(userId(context), draftId);
        } catch (RuntimeException exception) {
            log.warn("单篇测试笔记工具查询失败 exceptionType={}", exception.getClass().getSimpleName());
            return SingleNoteWorkflowResult.failure("STATUS_TEST_NOTE", "TEST_NOTE_TOOL_ERROR", "测试笔记状态查询失败");
        }
    }

    private String userId(ToolContext context) {
        Object value = context == null || context.getContext() == null
                ? null : context.getContext().get("userId");
        return value == null ? null : value.toString();
    }
}
