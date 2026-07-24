package com.example.ilinkbot.handler;

import com.example.ilinkbot.config.FileGenerationProperties;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.model.file.FileGenerationResult;
import com.example.ilinkbot.service.file.FileGenerationService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 校验文件生成请求并提交到独立异步队列。 */
@Slf4j
@Component
public class FileGenerationCommandHandler {
    private static final List<String> QUESTION_PREFIXES = List.of(
            "\u5982\u4f55", "\u600e\u4e48", "\u600e\u6837", "\u80fd\u5426", "\u662f\u5426",
            "\u53ef\u4ee5", "\u80fd\u4e0d\u80fd", "\u53ef\u4e0d\u53ef\u4ee5", "\u8bf7\u95ee"
    );

    private static final List<String> POLITE_PREFIXES = List.of(
            "\u9ebb\u70e6\u5e2e\u6211", "\u9ebb\u70e6\u7ed9\u6211", "\u8bf7\u5e2e\u6211", "\u8bf7\u7ed9\u6211",
            "\u5e2e\u6211", "\u7ed9\u6211", "\u9ebb\u70e6", "\u8bf7"
    );

    private static final List<String> FILE_ACTION_PREFIXES = List.of(
            "\u751f\u6210", "\u521b\u5efa", "\u5236\u4f5c", "\u5bfc\u51fa", "\u5199\u4e00\u4efd", "\u505a\u4e00\u4efd"
    );

    private static final List<String> VISUAL_HINTS = List.of(
            "\u56fe\u7247", "\u7167\u7247", "\u63d2\u753b", "\u56fe\u50cf"
    );

    private final FileGenerationService generationService;
    private final FileGenerationProperties properties;
    private final WechatInteractionService interactionService;
    private final ThreadPoolTaskExecutor executor;

    public FileGenerationCommandHandler(FileGenerationService generationService, FileGenerationProperties properties,
            WechatInteractionService interactionService,
            @Qualifier("fileGenerationExecutor") ThreadPoolTaskExecutor executor) {
        this.generationService = generationService;
        this.properties = properties;
        this.interactionService = interactionService;
        this.executor = executor;
    }

    public boolean supports(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }

        String value = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "").trim();
        if (startsWithAny(value, QUESTION_PREFIXES) || looksLikeQuestion(value) || containsAny(value, VISUAL_HINTS)) {
            return false;
        }

        boolean hasFormat = value.matches(".*(word|docx|excel|xlsx|pdf|txt|markdown|\\.md|文档|表格|文件).*");
        return hasFormat && startsWithAny(stripPolitePrefix(value), FILE_ACTION_PREFIXES);
    }

    private boolean looksLikeQuestion(String value) {
        return value.endsWith("?") || value.endsWith("？") || value.endsWith("吗");
    }

    private String stripPolitePrefix(String value) {
        for (String prefix : POLITE_PREFIXES) {
            if (value.startsWith(prefix)) {
                return value.substring(prefix.length());
            }
        }
        return value;
    }

    private boolean startsWithAny(String value, List<String> prefixes) {
        return prefixes.stream().anyMatch(value::startsWith);
    }

    private boolean containsAny(String value, List<String> hints) {
        return hints.stream().anyMatch(value::contains);
    }

    public FileGenerationResult handle(String userId, String request) {
        if (!StringUtils.hasText(request)) return new FileGenerationResult(false, "请说明要生成的文件内容和格式。");
        if (!properties.isEnabled()) return new FileGenerationResult(false, "文件生成功能暂时没有开启。");
        if (request.length() > properties.getMaxRequestLength())
            return new FileGenerationResult(false, "文件要求过长，请精简到 " + properties.getMaxRequestLength() + " 字以内。");
        try {
            executor.execute(() -> generationService.generateAndSend(userId, request.trim()));
            log.info("流程=文件生成 步骤=任务进入异步队列 userId={} 请求字符数={} 队列长度={}",
                    userId, request.length(), queueSize());
            return new FileGenerationResult(true, interactionService.processingNotice(ProcessingKind.FILE_REPLY));
        } catch (RejectedExecutionException e) {
            return new FileGenerationResult(false, "当前文件生成任务较多，请稍后再试。");
        }
    }

    private int queueSize() { return executor.getThreadPoolExecutor() == null ? 0 : executor.getThreadPoolExecutor().getQueue().size(); }
}
