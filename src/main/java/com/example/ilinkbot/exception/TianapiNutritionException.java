package com.example.ilinkbot.exception;

/** 调用天聚数行营养成分表或解析其响应失败时使用的安全异常。 */
public class TianapiNutritionException extends RuntimeException {

    private final String errorCode;

    /** 创建不携带底层异常的营养 API 异常。 */
    public TianapiNutritionException(String errorCode, String safeMessage) {
        super(safeMessage);
        this.errorCode = errorCode;
    }

    /** 创建携带底层异常但对外仅暴露安全消息的营养 API 异常。 */
    public TianapiNutritionException(String errorCode, String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.errorCode = errorCode;
    }

    /** 返回可写入结构化 Tool 结果的错误码。 */
    public String errorCode() {
        return errorCode;
    }
}
