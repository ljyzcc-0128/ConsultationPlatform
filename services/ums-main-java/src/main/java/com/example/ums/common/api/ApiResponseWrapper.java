package com.example.ums.common.api;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.Map;

/**
 * 全局响应包装 Advice：把 Controller 成功响应统一包装为 {@link ApiResult}。
 *
 * 包装排除范围（保持既有契约，前端/外部系统已依赖）：
 * - 错误响应：GlobalExceptionHandler 产出的 {"error": ..., "code": ...} 结构不动，
 *   前端错误处理按 HTTP 状态码 + error 字段工作；
 * - /internal/**：爬虫等外部系统对接契约；
 * - /actuator/**：Spring Boot 管理端点自有格式；
 * - /error、/api/mock-iam/**：框架与测试桩端点；
 * - 已包装响应（ApiResult 实例）与原始类型（String/byte[]）直接放行。
 */
@RestControllerAdvice
public class ApiResponseWrapper implements ResponseBodyAdvice<Object> {

    private static final String[] EXCLUDED_PATH_PREFIXES = {
            "/internal/", "/actuator", "/error", "/api/mock-iam/"
    };

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        // void / ResponseEntity<Void>（302 重定向、204）无 body，由 beforeBodyWrite 的 null 检查兜底
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedMediaType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request, ServerHttpResponse response) {
        if (body == null) {
            return null;
        }
        // 原始类型不做包装（文件/字符串输出）
        if (body instanceof String || body instanceof byte[] || body instanceof ApiResult) {
            return body;
        }
        // 错误响应契约保持：{"error": ...} 由 GlobalExceptionHandler 直接返回
        if (body instanceof Map<?, ?> map && map.containsKey("error")) {
            return body;
        }
        String path = request instanceof ServletServerHttpRequest servlet
                ? servlet.getServletRequest().getRequestURI()
                : "";
        for (String prefix : EXCLUDED_PATH_PREFIXES) {
            if (path.startsWith(prefix)) {
                return body;
            }
        }
        return ApiResult.success(body);
    }
}
