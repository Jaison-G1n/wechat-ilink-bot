package com.example.ilinkbot.model.common;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResultDTO<T>(
    int code,
    String message,
    T data
) {
    public static final int SUCCESS = 0;
    public static final int ERROR = 1;

    public static <T> ResultDTO<T> success(T data) {
        return new ResultDTO<>(SUCCESS, "success", data);
    }

    public static <T> ResultDTO<T> failure(String message) {
        return new ResultDTO<>(ERROR, message, null);
    }

    public static <T> ResultDTO<T> failure(int code, String message) {
        return new ResultDTO<>(code, message, null);
    }
}
