package com.example.ums.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JWT 签发与校验单元测试（无 Spring 上下文）。
 */
class JwtTokenProviderTest {

    private static final String SECRET = "unit-test-secret-key-with-32-bytes-min!";

    private JwtTokenProvider provider(long ttlMinutes) {
        return new JwtTokenProvider(SECRET, ttlMinutes, "local");
    }

    private UserPrincipal principal() {
        return new UserPrincipal("u-001", "admin", "管理员",
                List.of("USER", "ADMIN"), "LOCAL", null);
    }

    @Test
    @DisplayName("生成后可解析回原用户信息")
    void generateAndParseRoundTrip() {
        JwtTokenProvider provider = provider(480);
        UserPrincipal parsed = provider.parseAndValidate(provider.generate(principal()));

        assertThat(parsed.userId()).isEqualTo("u-001");
        assertThat(parsed.username()).isEqualTo("admin");
        assertThat(parsed.roles()).containsExactly("USER", "ADMIN");
        assertThat(parsed.provider()).isEqualTo("LOCAL");
    }

    @Test
    @DisplayName("过期 token 解析抛 ExpiredJwtException")
    void expiredTokenRejected() {
        JwtTokenProvider provider = provider(0); // TTL=0 → 立即过期
        String token = provider.generate(principal());

        assertThatThrownBy(() -> provider.parseAndValidate(token))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("篡改 token 解析抛 JwtException")
    void tamperedTokenRejected() {
        JwtTokenProvider provider = provider(480);
        String token = provider.generate(principal());
        String tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThatThrownBy(() -> provider.parseAndValidate(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("密钥不足 32 字节启动失败（fail-fast）")
    void weakSecretRejected() {
        assertThatThrownBy(() -> new JwtTokenProvider("short-secret", 480, "local"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("密钥强度不足");
    }

    @Test
    @DisplayName("prod 环境禁止默认密钥")
    void prodProfileRejectsDefaultSecret() {
        assertThatThrownBy(() -> new JwtTokenProvider(
                JwtTokenProvider.DEV_DEFAULT_SECRET, 480, "prod"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("生产环境禁止使用默认 JWT 密钥");
    }

    @Test
    @DisplayName("dev 环境允许默认密钥（仅 warn）")
    void devProfileAllowsDefaultSecret() {
        JwtTokenProvider provider = new JwtTokenProvider(
                JwtTokenProvider.DEV_DEFAULT_SECRET, 480, "local");
        UserPrincipal parsed = provider.parseAndValidate(provider.generate(principal()));
        assertThat(parsed.userId()).isEqualTo("u-001");
    }
}
