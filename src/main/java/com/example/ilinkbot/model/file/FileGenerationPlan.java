package com.example.ilinkbot.model.file;

import java.util.List;

/** 大模型整理后的完整文件生成计划。 */
public record FileGenerationPlan(
        FileFormat format,
        String fileName,
        String title,
        String author,
        List<FileSection> sections,
        List<FileTable> tables,
        FileStyle style,
        String sourceRequest
) {
    public FileGenerationPlan {
        format = format == null ? FileFormat.DOCX : format;
        title = title == null || title.isBlank() ? "机器人生成文件" : title.trim();
        author = author == null || author.isBlank() ? "ClawBot" : author.trim();
        fileName = normalizeFileName(fileName, title, format);
        sections = sections == null ? List.of() : List.copyOf(sections);
        tables = tables == null ? List.of() : List.copyOf(tables);
        style = style == null ? new FileStyle(null, 18, 12) : style;
        sourceRequest = sourceRequest == null ? "" : sourceRequest;
    }

    /** 清理路径字符并确保文件名带正确扩展名。 */
    private static String normalizeFileName(String value, String title, FileFormat format) {
        String name = value == null || value.isBlank() ? title : value.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_")
                .replaceFirst("(?i)\\.(docx|xlsx|pdf|txt|md)$", "")
                .strip();
        if (name.isBlank()) {
            name = "机器人生成文件";
        }
        if (name.length() > 80) {
            name = name.substring(0, 80);
        }
        return name + "." + format.extension();
    }
}
