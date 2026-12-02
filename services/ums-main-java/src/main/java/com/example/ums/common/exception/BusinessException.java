package com.example.ums.common.exception;

/**
 * 业务异常：Service 层业务规则不满足时抛出，
 * 由 {@code GlobalExceptionHandler} 统一转换为错误响应（{"error": msg, "code": ...}）。
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getDefaultMessage());
        this.errorCode = errorCode;
    }

    /** 使用自定义消息覆盖错误码默认消息（保留错误码与 HTTP 状态） */
    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() { return errorCode; }
}
