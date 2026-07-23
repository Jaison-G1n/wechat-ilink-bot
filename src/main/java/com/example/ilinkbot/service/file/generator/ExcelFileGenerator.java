package com.example.ilinkbot.service.file.generator;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.GeneratedFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/** 使用 Apache POI 生成 XLSX 文件。 */
@Component
public class ExcelFileGenerator implements FileGenerator {

    @Override
    public boolean supports(FileFormat format) {
        return format == FileFormat.XLSX;
    }

    @Override
    public GeneratedFile generate(FileGenerationPlan plan) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            headerStyle.setFont(font);
            if (plan.tables().isEmpty()) {
                var sheet = workbook.createSheet("内容");
                int rowIndex = 0;
                for (var section : plan.sections()) {
                    var heading = sheet.createRow(rowIndex++).createCell(0);
                    heading.setCellValue(section.heading());
                    heading.setCellStyle(headerStyle);
                    sheet.createRow(rowIndex++).createCell(0).setCellValue(section.content());
                }
                sheet.setColumnWidth(0, 12000);
            } else {
                int sheetNumber = 1;
                for (var table : plan.tables()) {
                    String sheetName = safeSheetName(table.title(), sheetNumber++);
                    var sheet = workbook.createSheet(sheetName);
                    var header = sheet.createRow(0);
                    for (int i = 0; i < table.headers().size(); i++) {
                        var cell = header.createCell(i);
                        cell.setCellValue(table.headers().get(i));
                        cell.setCellStyle(headerStyle);
                    }
                    for (int r = 0; r < table.rows().size(); r++) {
                        var row = sheet.createRow(r + 1);
                        var values = table.rows().get(r);
                        for (int c = 0; c < values.size(); c++) {
                            row.createCell(c).setCellValue(values.get(c));
                        }
                    }
                    for (int i = 0; i < table.headers().size(); i++) {
                        sheet.autoSizeColumn(i);
                    }
                }
            }
            workbook.write(output);
            return new GeneratedFile(output.toByteArray(), plan.fileName(), FileFormat.XLSX);
        }
    }

    private String safeSheetName(String title, int number) {
        String value = title == null || title.isBlank() ? "表格" + number : title.replaceAll("[\\\\/?*\\[\\]:]", "_");
        return value.length() > 31 ? value.substring(0, 31) : value;
    }
}
