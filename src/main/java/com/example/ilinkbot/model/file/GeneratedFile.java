package com.example.ilinkbot.model.file;

/** 已编码完成、可以保存和发送的文件。 */
public record GeneratedFile(byte[] bytes, String fileName, FileFormat format) {
    public GeneratedFile {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("生成文件内容不能为空");
        }
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }
}
