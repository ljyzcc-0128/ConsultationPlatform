package com.example.ums.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 统一错误码枚举：错误码 + 默认消息 + HTTP 状态码。
 * 业务代码抛 {@link BusinessException} 时优先使用本枚举，避免魔法字符串散落各处。
 */
public enum ErrorCode {

    /** 参数错误（Bean Validation / 手动校验） */
    PARAM_ERROR("PARAM_ERROR", "请求参数不正确", HttpStatus.BAD_REQUEST),

    /** 未登录或凭证无效 */
    UNAUTHORIZED("UNAUTHORIZED", "未登录或登录已过期", HttpStatus.UNAUTHORIZED),

    /** 已登录但无权限 */
    FORBIDDEN("FORBIDDEN", "没有操作权限", HttpStatus.FORBIDDEN),

    /** 资源不存在 */
    NOT_FOUND("NOT_FOUND", "资源不存在", HttpStatus.NOT_FOUND),

    /** 业务冲突（如唯一键重复、状态不允许） */
    CONFLICT("CONFLICT", "资源冲突", HttpStatus.CONFLICT),

    /** 一般业务规则不满足 */
    BUSINESS_ERROR("BUSINESS_ERROR", "业务处理失败", HttpStatus.BAD_REQUEST),

    /** 未预期的系统异常 */
    SYSTEM_ERROR("SYSTEM_ERROR", "服务器内部错误", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String defaultMessage;
    private final HttpStatus httpStatus;

    ErrorCode(String code, String defaultMessage, HttpStatus httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    public String getCode() { return code; }

    public String getDefaultMessage() { return defaultMessage; }

    public HttpStatus getHttpStatus() { return httpStatus; }
}
