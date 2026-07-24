package com.example.ilinkbot.model.file;

import java.util.List;

/** 文件中的结构化表格。 */
public record FileTable(String title, List<String> headers, List<List<String>> rows) {
    public FileTable {
        headers = headers == null ? List.of() : List.copyOf(headers);
        rows = rows == null ? List.of() : rows.stream().map(List::copyOf).toList();
    }
}
