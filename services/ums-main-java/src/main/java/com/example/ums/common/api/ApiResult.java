package com.example.ums.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 统一响应包装：所有业务 REST 成功响应统一为
 * {"code": "OK", "message": "success", "data": ..., "timestamp": 毫秒}。
 *
 * 契约约定：
 * - 错误响应不使用本类，保持 {"error": 消息, "code": 错误码} + HTTP 状态码
 *   （由 GlobalExceptionHandler 产出，前端按 HTTP 状态码处理）；
 * - HTTP 状态码表达请求处理结果，code 字段表达业务结果，二者分离；
 * - 分页结构（NewsPageDto 等）作为 data 字段内容，不在本层重复包装分页元信息。
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiResult<T>(String code, String message, T data, long timestamp) {

    public static final String OK = "OK";

    public static <T> ApiResult<T> success(T data) {
        return new ApiResult<>(OK, "success", data, System.currentTimeMillis());
    }

    public static <T> ApiResult<T> success(String message, T data) {
        return new ApiResult<>(OK, message, data, System.currentTimeMillis());
    }

    public static ApiResult<Void> success() {
        return new ApiResult<>(OK, "success", null, System.currentTimeMillis());
    }
}
