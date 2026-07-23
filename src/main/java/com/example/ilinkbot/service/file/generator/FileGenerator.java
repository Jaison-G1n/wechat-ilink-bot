package com.example.ilinkbot.service.file.generator;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.GeneratedFile;
import java.io.IOException;

/** 单一文件格式生成器的统一接口。 */
public interface FileGenerator {
    boolean supports(FileFormat format);
    GeneratedFile generate(FileGenerationPlan plan) throws IOException;
}
