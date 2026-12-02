package com.example.ums.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * URL 哈希工具单元测试。
 */
class UrlHashCalculatorTest {

    @Test
    @DisplayName("SHA-256 输出 64 位小写 hex")
    void sha256Format() {
        String hash = UrlHashCalculator.sha256Hex("https://example.com/news/1");
        assertThat(hash).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("相同输入哈希一致，不同输入哈希不同")
    void deterministicAndDistinct() {
        String a1 = UrlHashCalculator.sha256Hex("https://example.com/a");
        String a2 = UrlHashCalculator.sha256Hex("https://example.com/a");
        String b = UrlHashCalculator.sha256Hex("https://example.com/b");

        assertThat(a1).isEqualTo(a2).isNotEqualTo(b);
    }

    @Test
    @DisplayName("空字符串可计算（与标准 SHA-256 口径一致）")
    void emptyString() {
        // SHA-256("") = e3b0c442...
        assertThat(UrlHashCalculator.sha256Hex(""))
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }
}
