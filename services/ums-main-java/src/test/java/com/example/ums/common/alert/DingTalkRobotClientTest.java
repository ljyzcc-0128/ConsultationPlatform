package com.example.ums.common.alert;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DingTalkRobotClient 加签单元测试：校验加签 URL 拼接与 HmacSHA256 摘要结果。
 */
class DingTalkRobotClientTest {

    private final DingTalkRobotClient client =
            new DingTalkRobotClient(new AlertProperties(), new ObjectMapper());

    /** 未配置 secret 时不加签，原样返回 webhook */
    @Test
    void noSecretReturnsRawWebhook() {
        String webhook = "https://oapi.dingtalk.com/robot/send?access_token=tok";
        assertEquals(webhook, client.buildSignedUrl(webhook, ""));
    }

    /** 配置 secret 时追加 timestamp 与 sign，且 sign 与独立计算的 HmacSHA256 一致 */
    @Test
    void signedUrlContainsValidSign() throws Exception {
        String webhook = "https://oapi.dingtalk.com/robot/send?access_token=tok";
        String secret = "SECtestsecret";
        String url = client.buildSignedUrl(webhook, secret);

        assertTrue(url.startsWith(webhook + "&timestamp="), url);
        String timestamp = null;
        String sign = null;
        String query = url.substring(url.indexOf('?') + 1);
        for (String kv : query.split("&")) {
            if (kv.startsWith("timestamp=")) {
                timestamp = kv.substring("timestamp=".length());
            } else if (kv.startsWith("sign=")) {
                sign = kv.substring("sign=".length());
            }
        }
        assertNotNull(timestamp, "缺少 timestamp 参数");
        assertNotNull(sign, "缺少 sign 参数");
        assertEquals(expectedSign(timestamp, secret), sign);
    }

    /** 独立实现：timestamp + "\n" + secret → HmacSHA256 → Base64 → URLEncode */
    private String expectedSign(String timestamp, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] raw = mac.doFinal((timestamp + "\n" + secret).getBytes(StandardCharsets.UTF_8));
        return URLEncoder.encode(Base64.getEncoder().encodeToString(raw), StandardCharsets.UTF_8);
    }
}
