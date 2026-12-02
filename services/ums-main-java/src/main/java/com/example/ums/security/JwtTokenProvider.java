package com.example.ums.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

/**
 * JWT 签发与校验（HS256）。
 *
 * 密钥安全纪律：
 * - HS256 要求密钥 ≥ 32 字节（256bit），不足时启动即失败（fail-fast），避免弱签名；
 * - 生产环境（prod profile）禁止使用内置默认密钥，必须通过
 *   环境变量 UMS_SECURITY_JWT_SECRET 注入，缺失时拒绝启动。
 */
@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);

    /** 仅限本地/开发环境使用的默认密钥；prod 检测到该值直接拒绝启动 */
    static final String DEV_DEFAULT_SECRET = "dev-only-secret-change-me-in-production-32bytes";

    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final long ttlMillis;

    public JwtTokenProvider(
            @Value("${ums.security.jwt.secret:dev-only-secret-change-me-in-production-32bytes}") String secret,
            @Value("${ums.security.jwt.ttl-minutes:480}") long ttlMinutes,
            @Value("${spring.profiles.active:}") String activeProfiles) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT 密钥强度不足：HS256 要求至少 " + MIN_SECRET_BYTES + " 字节，请配置 ums.security.jwt.secret");
        }
        if (isProd(activeProfiles) && DEV_DEFAULT_SECRET.equals(secret)) {
            throw new IllegalStateException(
                    "生产环境禁止使用默认 JWT 密钥，请通过环境变量 UMS_SECURITY_JWT_SECRET 注入独立密钥");
        }
        if (DEV_DEFAULT_SECRET.equals(secret)) {
            log.warn("正在使用开发默认 JWT 密钥，仅供本地/开发环境；生产部署前必须更换");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlMillis = ttlMinutes * 60_000;
    }

    private static boolean isProd(String activeProfiles) {
        for (String p : activeProfiles.split(",")) {
            if ("prod".equalsIgnoreCase(p.trim())) {
                return true;
            }
        }
        return false;
    }

    public String generate(UserPrincipal p) {
        Date now = new Date();
        return Jwts.builder()
                .subject(p.userId())
                .claim("username", p.username())
                .claim("displayName", p.displayName())
                .claim("roles", p.roles())
                .claim("provider", p.provider())
                .claim("externalId", p.externalId())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMillis))
                .signWith(key)
                .compact();
    }

    @SuppressWarnings("unchecked")
    public UserPrincipal parseAndValidate(String jwt) throws JwtException {
        Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(jwt).getPayload();
        return new UserPrincipal(
            claims.getSubject(),
            claims.get("username", String.class),
            claims.get("displayName", String.class),
            claims.get("roles", List.class),
            claims.get("provider", String.class),
            claims.get("externalId", String.class)
        );
    }
}
