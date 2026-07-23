package com.example.ilinkbot.exception;

/** 调用和风天气服务或解析其响应时抛出的异常。 */
public class QWeatherException extends RuntimeException {

    public QWeatherException(String message) {
        super(message);
    }

    public QWeatherException(String message, Throwable cause) {
        super(message, cause);
    }
}
