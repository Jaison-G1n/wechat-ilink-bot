package com.example.ilinkbot.service.file;

import com.example.ilinkbot.config.FileGenerationProperties;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.GeneratedFile;
import com.example.ilinkbot.service.file.generator.FileGenerator;
import com.example.ilinkbot.service.wechat.WechatFileSendService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 编排文件规划、编码、本地存储、数据库记录和微信发送。 */
@Slf4j
@Service
public class FileGenerationService {
    private final FileContentPlanningService planningService;
    private final List<FileGenerator> generators;
    private final FileGenerationProperties properties;
    private final MediaStorageService storageService;
    private final WechatFileSendService fileSendService;
    private final WechatInteractionService interactionService;

    public FileGenerationService(FileContentPlanningService planningService, List<FileGenerator> generators,
            FileGenerationProperties properties, MediaStorageService storageService,
            WechatFileSendService fileSendService, WechatInteractionService interactionService) {
        this.planningService = planningService;
        this.generators = List.copyOf(generators);
        this.properties = properties;
        this.storageService = storageService;
        this.fileSendService = fileSendService;
        this.interactionService = interactionService;
    }

    public void generateAndSend(String userId, String request) {
        long startedAt = System.nanoTime();
        try {
            FileGenerationPlan plan = planningService.plan(userId, request);
            FileGenerator generator = generators.stream().filter(candidate -> candidate.supports(plan.format()))
                    .findFirst().orElseThrow(() -> new IllegalStateException("没有找到文件生成器：" + plan.format()));
            log.info("流程=文件生成 步骤=开始编码 userId={} 格式={} 文件名={}", userId, plan.format(), plan.fileName());
            GeneratedFile file = generator.generate(plan);
            if (file.bytes().length > properties.getMaxFileBytes()) {
                throw new IllegalArgumentException("生成文件超过大小限制：" + properties.getMaxFileBytes() + " 字节");
            }
            StoredMedia stored = storageService.store(new MediaStorageRequest(
                    file.bytes(), MediaType.FILE, file.format().mimeType(), Instant.now()));
            log.info("流程=文件生成 步骤=本地保存完成 userId={} 路径={} 字节数={}",
                    userId, stored.relativeStoragePath(), stored.sizeBytes());
            fileSendService.send(userId, file, stored);
            log.info("流程=文件生成 步骤=全部完成 userId={} 耗时={}ms", userId, elapsedMillis(startedAt));
        } catch (Exception e) {
            log.error("流程=文件生成 步骤=生成或发送失败 userId={} 耗时={}ms", userId, elapsedMillis(startedAt), e);
            String message = e.getMessage() == null || e.getMessage().isBlank() ? "请检查要求后稍后重试" : e.getMessage();
            interactionService.sendText(userId, "文件生成失败：" + message);
        }
    }

    private long elapsedMillis(long startedAt) { return (System.nanoTime() - startedAt) / 1_000_000; }
}
