package com.example.ilinkbot.model.file;

import java.util.Locale;

/** 机器人支持生成的文件格式。 */
public enum FileFormat {
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PDF("pdf", "application/pdf"),
    TXT("txt", "text/plain; charset=UTF-8"),
    MD("md", "text/markdown; charset=UTF-8");

    private final String extension;
    private final String mimeType;

    FileFormat(String extension, String mimeType) {
        this.extension = extension;
        this.mimeType = mimeType;
    }

    public String extension() {
        return extension;
    }

    public String mimeType() {
        return mimeType;
    }

    /** 容错解析大模型返回的格式名称。 */
    public static FileFormat from(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "xls", "xlsx", "excel", "表格" -> XLSX;
            case "pdf" -> PDF;
            case "txt", "text", "纯文本" -> TXT;
            case "md", "markdown" -> MD;
            default -> DOCX;
        };
    }
}
