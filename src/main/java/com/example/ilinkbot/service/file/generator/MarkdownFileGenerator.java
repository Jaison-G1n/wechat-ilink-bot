package com.example.ilinkbot.service.file.generator;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.GeneratedFile;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

/** 将文件计划编码为 UTF-8 Markdown。 */
@Component
public class MarkdownFileGenerator implements FileGenerator {
    @Override public boolean supports(FileFormat format) { return format == FileFormat.MD; }

    @Override
    public GeneratedFile generate(FileGenerationPlan plan) {
        StringBuilder text = new StringBuilder("# ").append(plan.title()).append("\n\n");
        plan.sections().forEach(section -> text.append("## ").append(section.heading()).append("\n\n")
                .append(section.content()).append("\n\n"));
        plan.tables().forEach(table -> {
            text.append("## ").append(table.title()).append("\n\n");
            if (!table.headers().isEmpty()) {
                text.append("| ").append(String.join(" | ", table.headers())).append(" |\n| ")
                        .append(String.join(" | ", java.util.Collections.nCopies(table.headers().size(), "---"))).append(" |\n");
                table.rows().forEach(row -> text.append("| ").append(String.join(" | ", row)).append(" |\n"));
            }
            text.append('\n');
        });
        return new GeneratedFile(text.toString().getBytes(StandardCharsets.UTF_8), plan.fileName(), FileFormat.MD);
    }
}
