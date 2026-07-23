package com.example.ilinkbot.service.file.generator;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.FileSection;
import com.example.ilinkbot.model.file.FileStyle;
import com.example.ilinkbot.model.file.FileTable;
import com.example.ilinkbot.config.FileGenerationProperties;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

class FileGeneratorsTests {
    @Test void generatesReadableDocx() throws Exception {
        var file = new WordFileGenerator().generate(plan(FileFormat.DOCX));
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(file.bytes()))) {
            assertThat(document.getParagraphs()).anyMatch(paragraph -> paragraph.getText().contains("项目周报"));
        }
    }

    @Test void generatesReadableXlsx() throws Exception {
        var file = new ExcelFileGenerator().generate(plan(FileFormat.XLSX));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(file.bytes()))) {
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo("文件生成");
        }
    }

    @Test void generatesUtf8TextAndMarkdown() {
        String text = new String(new TextFileGenerator().generate(plan(FileFormat.TXT)).bytes(), StandardCharsets.UTF_8);
        String markdown = new String(new MarkdownFileGenerator().generate(plan(FileFormat.MD)).bytes(), StandardCharsets.UTF_8);
        assertThat(text).contains("完成文件生成");
        assertThat(markdown).contains("# 项目周报", "| 功能 | 状态 |");
    }

    @Test void generatesPdfWhenWindowsChineseFontExists() throws Exception {
        java.nio.file.Path font = java.nio.file.Path.of("C:/Windows/Fonts/msyh.ttc");
        Assumptions.assumeTrue(java.nio.file.Files.isRegularFile(font));
        FileGenerationProperties properties = new FileGenerationProperties();
        properties.setPdfFontPath(font.toString());
        var file = new PdfFileGenerator(properties).generate(plan(FileFormat.PDF));
        assertThat(new String(file.bytes(), 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
    }

    private FileGenerationPlan plan(FileFormat format) {
        return new FileGenerationPlan(format, "项目周报", "项目周报", "ClawBot",
                List.of(new FileSection("本周工作", "完成文件生成。")),
                List.of(new FileTable("进度", List.of("功能", "状态"), List.of(List.of("文件生成", "完成")))),
                new FileStyle("Microsoft YaHei", 18, 12), "生成项目周报");
    }
}
