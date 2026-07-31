package com.example.ilinkbot.model.blogger;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** MCP 发布接口的可选参数。标题、正文和图片从已审核草稿读取，不允许接口覆盖。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record XiaohongshuPublishOptions(
        String visibility,
        Boolean isOriginal,
        String scheduleAt,
        List<String> products) {

    public String visibilityOrDefault() {
        return visibility == null || visibility.isBlank() ? "公开可见" : visibility;
    }

    public boolean isOriginalOrDefault() {
        return Boolean.TRUE.equals(isOriginal);
    }

    public List<String> productsOrEmpty() {
        return products == null ? List.of() : List.copyOf(products);
    }
}
