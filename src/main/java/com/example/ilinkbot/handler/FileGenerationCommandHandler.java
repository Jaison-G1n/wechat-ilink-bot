package com.example.ilinkbot.handler;

import com.example.ilinkbot.config.FileGenerationProperties;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.model.file.FileGenerationResult;
import com.example.ilinkbot.service.file.FileGenerationService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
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
        if (!StringUtils.hasText(text)) return false;
        String value = text.toLowerCase(Locale.ROOT);
        boolean hasFormat = value.matches(".*(word|docx|excel|xlsx|pdf|txt|markdown|\\.md|文档|表格|文件).*");
        boolean hasAction = value.matches(".*(生成|创建|制作|导出|写一份|做一份).*");
        return hasFormat && hasAction;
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
