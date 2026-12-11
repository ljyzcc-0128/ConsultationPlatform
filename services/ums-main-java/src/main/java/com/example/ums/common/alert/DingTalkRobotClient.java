package com.example.ums.common.alert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 钉钉群「自定义机器人」Webhook 客户端（加签方式）。
 *
 * <p>加签算法：{@code timestamp + "\n" + secret} 以 HmacSHA256 计算摘要，Base64 编码后
 * URLEncode 作为 {@code sign} 参数；{@code timestamp} 为毫秒，与钉钉服务器时差需在 1 小时内。
 *
 * <p>发送 markdown 消息后校验响应 {@code errcode}：0 成功，否则记录日志但<b>不重试</b>
 * （避免加剧钉钉限频）。通道失败静默降级，绝不向业务线程抛错。
 */
@Component
@EnableConfigurationProperties(AlertProperties.class)
@RequiredArgsConstructor
public class DingTalkRobotClient {

    private static final Logger log = LoggerFactory.getLogger(DingTalkRobotClient.class);

    private final AlertProperties props;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /**
     * 发送 markdown 消息到群机器人。
     *
     * @return 是否发送成功（errcode=0）；失败仅记日志，不抛错
     */
    public boolean sendMarkdown(String title, String markdown) {
        String webhook = props.getWebhook();
        if (webhook == null || webhook.isBlank()) {
            log.warn("钉钉告警未配置 webhook（UMS_ALERT_WEBHOOK），本次告警丢弃");
            return false;
        }
        String url = buildSignedUrl(webhook, props.getSecret());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msgtype", "markdown");
        body.put("markdown", mapOf("title", title == null ? "" : title,
                "text", markdown == null ? "" : markdown));

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("钉钉群机器人告警发送失败 status={} body={}",
                        response.statusCode(), truncate(response.body(), 300));
                return false;
            }
            JsonNode resp = objectMapper.readTree(response.body());
            int errcode = resp.path("errcode").asInt(-1);
            if (errcode != 0) {
                log.warn("钉钉群机器人告警发送失败 errcode={} errmsg={}",
                        errcode, resp.path("errmsg").asText("unknown"));
                return false;
            }
            log.debug("钉钉群机器人告警发送成功: title={}", title);
            return true;
        } catch (Exception e) {
            // 通道异常静默降级：只记日志，不回抛业务
            log.warn("钉钉群机器人告警发送异常: {}", e.getMessage());
            return false;
        }
    }

    /** 生成带加签参数的 Webhook URL；secret 为空时不加签，直接返回原始地址（包级可见便于单测） */
    String buildSignedUrl(String webhook, String secret) {
        if (secret == null || secret.isBlank()) {
            return webhook;
        }
        long timestamp = System.currentTimeMillis();
        String stringToSign = timestamp + "\n" + secret;
        String sign = urlEncode(hmacSha256Base64(stringToSign, secret));
        String sep = webhook.contains("?") ? "&" : "?";
        return webhook + sep + "timestamp=" + timestamp + "&sign=" + sign;
    }

    /** HmacSHA256 计算摘要并 Base64 编码（包级可见便于单测） */
    String hmacSha256Base64(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(raw);
        } catch (Exception e) {
            // 理论上不会失败（HmacSHA256 为 JDK 内置）；返回空串让请求因 sign 错误而失败
            log.warn("HmacSHA256 加签计算失败: {}", e.getMessage());
            return "";
        }
    }

    private String urlEncode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
