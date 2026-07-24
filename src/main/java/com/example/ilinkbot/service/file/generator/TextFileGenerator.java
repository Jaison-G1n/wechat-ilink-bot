package com.example.ilinkbot.service.file.generator;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.GeneratedFile;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

/** 将文件计划编码为 UTF-8 纯文本。 */
@Component
public class TextFileGenerator implements FileGenerator {
    @Override public boolean supports(FileFormat format) { return format == FileFormat.TXT; }

    @Override
    public GeneratedFile generate(FileGenerationPlan plan) {
        StringBuilder text = new StringBuilder(plan.title()).append(System.lineSeparator()).append(System.lineSeparator());
        plan.sections().forEach(section -> text.append(section.heading()).append(System.lineSeparator())
                .append(section.content()).append(System.lineSeparator()).append(System.lineSeparator()));
        plan.tables().forEach(table -> {
            text.append(table.title()).append(System.lineSeparator());
            if (!table.headers().isEmpty()) text.append(String.join("\t", table.headers())).append(System.lineSeparator());
            table.rows().forEach(row -> text.append(String.join("\t", row)).append(System.lineSeparator()));
            text.append(System.lineSeparator());
        });
        return new GeneratedFile(text.toString().getBytes(StandardCharsets.UTF_8), plan.fileName(), FileFormat.TXT);
    }
}
