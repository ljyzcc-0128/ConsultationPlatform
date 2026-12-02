package com.example.ums.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 请求链路追踪：为每个 HTTP 请求生成/透传 traceId 写入 MDC，
 * 日志 pattern 通过 %X{traceId} 自动携带，方便按请求聚合排查问题。
 * 用户登录后同时写入 userId（若安全上下文可用）。
 * 请求结束统一清理 MDC，避免线程复用导致的日志串号。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestMdcFilter extends OncePerRequestFilter {

    private static final String TRACE_ID_HEADER = "X-Request-Id";
    private static final String MDC_TRACE_ID = "traceId";
    private static final String MDC_USER_ID = "userId";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String traceId = request.getHeader(TRACE_ID_HEADER);
            if (traceId == null || traceId.isBlank()) {
                traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            }
            MDC.put(MDC_TRACE_ID, traceId);
            response.setHeader(TRACE_ID_HEADER, traceId);
            putUserIdQuietly();
            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }

    /** MDC filter 在 Security 链之前执行，此时上下文通常为空；有则记录，无则跳过。 */
    private void putUserIdQuietly() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof com.example.ums.security.UserPrincipal principal) {
            MDC.put(MDC_USER_ID, principal.userId());
        }
    }
}
