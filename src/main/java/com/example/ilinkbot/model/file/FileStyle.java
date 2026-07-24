package com.example.ilinkbot.model.file;

/** 文件的基础文字样式。 */
public record FileStyle(String fontName, int titleFontSize, int bodyFontSize) {
    public FileStyle {
        fontName = fontName == null || fontName.isBlank() ? "Microsoft YaHei" : fontName.trim();
        titleFontSize = titleFontSize <= 0 ? 18 : titleFontSize;
        bodyFontSize = bodyFontSize <= 0 ? 12 : bodyFontSize;
    }
}
