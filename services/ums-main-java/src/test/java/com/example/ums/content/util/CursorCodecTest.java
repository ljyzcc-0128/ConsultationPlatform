package com.example.ums.content.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 时间线游标编解码单元测试。
 */
class CursorCodecTest {

    @Test
    @DisplayName("编码后解码还原 publishDate 与 articleId")
    void encodeDecodeRoundTrip() {
        LocalDate date = LocalDate.of(2026, 11, 26);
        String cursor = CursorCodec.encode(date, "article-001");

        CursorCodec.Cursor decoded = CursorCodec.decode(cursor);
        assertThat(decoded.publishDate()).isEqualTo(date);
        assertThat(decoded.articleId()).isEqualTo("article-001");
    }

    @Test
    @DisplayName("URL 安全 Base64：不含 + / 字符")
    void urlSafeEncoding() {
        String cursor = CursorCodec.encode(LocalDate.of(2026, 1, 1), "id");
        assertThat(cursor).doesNotContain("+", "/");
    }

    @Test
    @DisplayName("非法 Base64 抛 IllegalArgumentException")
    void invalidBase64Rejected() {
        assertThatThrownBy(() -> CursorCodec.decode("###not-base64###"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("游标格式非法");
    }

    @Test
    @DisplayName("缺少分隔符/日期非法的内容抛 IllegalArgumentException")
    void malformedContentRejected() {
        String noSep = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("nodatepart".getBytes());
        assertThatThrownBy(() -> CursorCodec.decode(noSep))
                .isInstanceOf(IllegalArgumentException.class);

        String badDate = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("abc|article-1".getBytes());
        assertThatThrownBy(() -> CursorCodec.decode(badDate))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
