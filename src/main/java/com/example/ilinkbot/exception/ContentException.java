package com.example.ilinkbot.exception;

public class ContentException extends RuntimeException {

    private final String errorCode;

    public ContentException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
