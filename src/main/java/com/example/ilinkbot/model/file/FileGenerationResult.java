package com.example.ilinkbot.model.file;

/** 文件生成命令提交给异步队列后的结果。 */
public record FileGenerationResult(boolean accepted, String reply) {
}
