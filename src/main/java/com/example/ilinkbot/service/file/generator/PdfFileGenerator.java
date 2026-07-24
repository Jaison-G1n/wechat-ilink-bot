package com.example.ilinkbot.service.file.generator;

import com.example.ilinkbot.config.FileGenerationProperties;
import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.GeneratedFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

/** 使用 OpenPDF 和用户配置的中文字体生成 PDF。 */
@Component
public class PdfFileGenerator implements FileGenerator {
    private final FileGenerationProperties properties;

    public PdfFileGenerator(FileGenerationProperties properties) {
        this.properties = properties;
    }

    @Override public boolean supports(FileFormat format) { return format == FileFormat.PDF; }

    @Override
    public GeneratedFile generate(FileGenerationPlan plan) throws IOException {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 42, 42, 50, 50);
            PdfWriter.getInstance(document, output);
            document.addAuthor(plan.author());
            document.addTitle(plan.title());
            document.open();
            BaseFont baseFont = loadChineseFont();
            Font titleFont = new Font(baseFont, plan.style().titleFontSize(), Font.BOLD);
            Font headingFont = new Font(baseFont, 14, Font.BOLD);
            Font bodyFont = new Font(baseFont, plan.style().bodyFontSize());
            document.add(new Paragraph(plan.title(), titleFont));
            for (var section : plan.sections()) {
                document.add(new Paragraph(section.heading(), headingFont));
                document.add(new Paragraph(section.content(), bodyFont));
            }
            for (var table : plan.tables()) {
                document.add(new Paragraph(table.title(), headingFont));
                int columns = Math.max(1, Math.max(table.headers().size(), table.rows().stream().mapToInt(java.util.List::size).max().orElse(0)));
                PdfPTable pdfTable = new PdfPTable(columns);
                table.headers().forEach(header -> pdfTable.addCell(new PdfPCell(new Phrase(header, headingFont))));
                table.rows().forEach(row -> {
                    for (int i = 0; i < columns; i++) pdfTable.addCell(new PdfPCell(new Phrase(i < row.size() ? row.get(i) : "", bodyFont)));
                });
                document.add(pdfTable);
            }
            document.close();
            return new GeneratedFile(output.toByteArray(), plan.fileName(), FileFormat.PDF);
        } catch (DocumentException e) {
            throw new IOException("生成 PDF 失败", e);
        }
    }

    private BaseFont loadChineseFont() throws IOException, DocumentException {
        Path font = properties.resolvedPdfFontPath();
        if (font == null || !Files.isRegularFile(font)) {
            throw new IOException("未找到 PDF 中文字体，请设置 FILE_PDF_FONT_PATH 指向 .ttf 或 .ttc 字体文件");
        }
        // TTC 是字体集合，OpenPDF 要求在路径后明确指定集合索引。
        String fontReference = font.toString().toLowerCase().endsWith(".ttc") ? font + ",0" : font.toString();
        return BaseFont.createFont(fontReference, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
    }
}
