package com.example.ums.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * CORS：允许前端来源跨域访问 /api/**。
 * 来源通过 ums.security.cors.allowed-origin-patterns（环境变量 UMS_CORS_ALLOWED_ORIGINS）配置，
 * 生产需包含部署域名（浏览器 POST 携带 Origin，反向代理下会被判定为跨域）。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${ums.security.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}")
    private String allowedOriginPatterns;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> patterns = java.util.Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        registry.addMapping("/api/**")
                .allowedOriginPatterns(patterns.toArray(new String[0]))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .maxAge(3600);
    }
}
