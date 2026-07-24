package com.example.ilinkbot.service.file.generator;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.FileTable;
import com.example.ilinkbot.model.file.GeneratedFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.stereotype.Component;

/** 使用 Apache POI 生成 DOCX 文件。 */
@Component
public class WordFileGenerator implements FileGenerator {

    @Override
    public boolean supports(FileFormat format) {
        return format == FileFormat.DOCX;
    }

    @Override
    public GeneratedFile generate(FileGenerationPlan plan) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            XWPFParagraph title = document.createParagraph();
            title.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
            addRun(title, plan.title(), plan.style().fontName(), plan.style().titleFontSize(), true);
            plan.sections().forEach(section -> {
                if (section.heading() != null && !section.heading().isBlank()) {
                    addRun(document.createParagraph(), section.heading(), plan.style().fontName(), 14, true);
                }
                if (section.content() != null) {
                    for (String line : section.content().split("\\R", -1)) {
                        addRun(document.createParagraph(), line, plan.style().fontName(), plan.style().bodyFontSize(), false);
                    }
                }
            });
            for (FileTable table : plan.tables()) {
                if (table.title() != null && !table.title().isBlank()) {
                    addRun(document.createParagraph(), table.title(), plan.style().fontName(), 13, true);
                }
                writeTable(document, table, plan.style().fontName(), plan.style().bodyFontSize());
            }
            document.getProperties().getCoreProperties().setCreator(plan.author());
            document.write(output);
            return new GeneratedFile(output.toByteArray(), plan.fileName(), FileFormat.DOCX);
        }
    }

    private void writeTable(XWPFDocument document, FileTable data, String font, int size) {
        int columns = Math.max(1, Math.max(data.headers().size(), data.rows().stream().mapToInt(java.util.List::size).max().orElse(0)));
        XWPFTable table = document.createTable(1, columns);
        for (int i = 0; i < columns; i++) {
            addRun(table.getRow(0).getCell(i).getParagraphs().getFirst(), i < data.headers().size() ? data.headers().get(i) : "", font, size, true);
        }
        data.rows().forEach(row -> {
            var cells = table.createRow().getTableCells();
            for (int i = 0; i < columns; i++) {
                addRun(cells.get(i).getParagraphs().getFirst(), i < row.size() ? row.get(i) : "", font, size, false);
            }
        });
    }

    private void addRun(XWPFParagraph paragraph, String text, String font, int size, boolean bold) {
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(font);
        run.setFontSize(size);
        run.setBold(bold);
    }
}
