package com.example.ums.config;

import com.example.ums.common.exception.BusinessException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全局异常处理：统一错误响应格式 {"error": 消息, "code": 错误码（可选）}，
 * 确保各业务模块抛出的异常被正确转换为 HTTP 状态码，
 * 而不会被 Spring Security 异常链误转为 401。
 *
 * 兼容性约束（前端已依赖 {"error": ...} 结构）：
 * - 401（BadCredentialsException / ResponseStatusException.UNAUTHORIZED）与
 *   403（Security 入口点/拒绝访问处理器）语义保持不变；
 * - 校验失败返回 400，error 为第一个字段校验消息，前端可直接展示。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 兜底错误消息：不向客户端暴露内部异常细节 */
    private static final String INTERNAL_ERROR_MSG = "服务器内部错误，请稍后重试";

    /**
     * 业务异常：按错误码的 HTTP 状态返回，响应体附加 code 便于前端/联调定位。
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(BusinessException ex) {
        log.warn("业务异常: code={}, message={}", ex.getErrorCode().getCode(), ex.getMessage());
        return ResponseEntity.status(ex.getErrorCode().getHttpStatus())
                .body(errorBody(ex.getMessage(), ex.getErrorCode().getCode()));
    }

    /**
     * 登录失败（用户不存在/密码错误/用户禁用等）→ 401。
     * 保持与原 AuthController try/catch 相同的状态语义，前端登录页依赖该行为。
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Map<String, Object>> handleBadCredentials(BadCredentialsException ex) {
        log.info("登录失败: {}", ex.getMessage());
        return ResponseEntity.status(401)
                .body(errorBody(ex.getMessage(), "BAD_CREDENTIALS"));
    }

    /**
     * 兼容历史代码：ResponseStatusException（如 409 冲突、SsoAuthController 中的错误转发）。
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();
        if (status >= 500) {
            log.error("ResponseStatusException: {}", ex.getMessage(), ex);
        } else {
            log.warn("ResponseStatusException: status={}, reason={}", status, ex.getReason());
        }
        return ResponseEntity.status(ex.getStatusCode())
                .body(errorBody(ex.getReason() != null ? ex.getReason() : "请求处理失败", null));
    }

    /**
     * @Valid @RequestBody 校验失败 → 400，error 取第一个字段校验消息。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getDefaultMessage())
                .orElse("请求参数不正确");
        log.info("参数校验失败: {}", message);
        return ResponseEntity.badRequest().body(errorBody(message, "PARAM_ERROR"));
    }

    /**
     * @RequestParam / @PathVariable 上的约束注解校验失败 → 400。
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> handleConstraintViolation(ConstraintViolationException ex) {
        String message = ex.getConstraintViolations().stream()
                .findFirst()
                .map(v -> v.getMessage())
                .orElse("请求参数不正确");
        log.info("参数校验失败: {}", message);
        return ResponseEntity.badRequest().body(errorBody(message, "PARAM_ERROR"));
    }

    /**
     * 方法级参数校验（Spring 6.1 @Validated 方法参数直接校验）→ 400。
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Map<String, Object>> handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        log.info("参数校验失败: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(errorBody("请求参数不正确", "PARAM_ERROR"));
    }

    /**
     * 请求体 JSON 解析失败（格式错误/类型不匹配）→ 400。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleMessageNotReadable(HttpMessageNotReadableException ex) {
        log.info("请求体解析失败: {}", ex.getMessage());
        return ResponseEntity.badRequest().body(errorBody("请求体格式错误", "PARAM_ERROR"));
    }

    /**
     * 请求路径不存在 → 404（Spring 6 静态资源兜底抛 NoResourceFoundException，
     * 必须与 500 兜底区分，避免把 404 误报为服务器错误）。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoResource(NoResourceFoundException ex) {
        log.info("路径不存在: {}", ex.getResourcePath());
        return ResponseEntity.status(404).body(errorBody("接口不存在", "NOT_FOUND"));
    }

    /**
     * HTTP 方法不支持 → 405。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        log.info("方法不支持: {}", ex.getMessage());
        return ResponseEntity.status(405).body(errorBody("请求方法不支持", "METHOD_NOT_ALLOWED"));
    }

    /**
     * 未捕获的运行时兜底 → 500，记录完整堆栈但对外只返回通用消息。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        log.error("未处理异常: {}", ex.getMessage(), ex);
        return ResponseEntity.internalServerError().body(errorBody(INTERNAL_ERROR_MSG, "SYSTEM_ERROR"));
    }

    private Map<String, Object> errorBody(String message, String code) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        if (code != null) {
            body.put("code", code);
        }
        return body;
    }
}
