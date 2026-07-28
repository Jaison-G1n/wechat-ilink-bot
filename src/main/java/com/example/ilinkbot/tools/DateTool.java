package com.example.ilinkbot.tools;

import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.service.date.DateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 暴露给大模型的日期查询与计算工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DateTool {

    public static final String NAME = "resolve_date";
    private final DateService dateService;

    /** 解析用户指定的相对日期、星期表达式或绝对日期。 */
    @Tool(name = NAME, description = "查询或计算可靠日期。用户询问今天、明天、后天、昨天、前天、"
            + "本周或上下周某天、某个具体日期是星期几时必须调用本工具，禁止自行推算日期。")
    public DateResult resolveDate(
            @ToolParam(description = "只填写日期表达式，例如今天、明天、周五、下周一、2026-07-25或2026年7月25日")
            String expression) {
        DateResult result;
        try {
            result = dateService.resolve(expression);
        } catch (RuntimeException exception) {
            log.warn("Date tool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("Date tool execution failure detail", exception);
            result = DateResult.failure(expression, "DATE_INTERNAL_ERROR", "date tool execution failed");
        }
        log.info("Spring AI date tool completed success={} errorCode={}", result.success(),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none");
        return result;
    }
}
