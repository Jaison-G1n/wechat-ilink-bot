package com.example.ilinkbot.exception;


public class LargeLanguageModelException
        extends RuntimeException {


    private final String code;


    public LargeLanguageModelException(
            String code,
            String message
    ){
        super(message);
        this.code = code;
    }


    public LargeLanguageModelException(
            String code,
            String message,
            Throwable cause
    ){
        super(message,cause);
        this.code = code;
    }


    public String getCode(){
        return code;
    }

}