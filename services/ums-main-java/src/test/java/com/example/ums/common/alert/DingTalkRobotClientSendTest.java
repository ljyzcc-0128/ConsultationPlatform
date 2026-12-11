package com.example.ums.common.alert;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DingTalkRobotClient 投递链路端到端测试：起本地 {@link HttpServer} 充当钉钉群机器人，
 * 断言实际发出的 URL（含加签）与请求体（markdown 结构），无需真实钉钉群即可验证通道。
 */
class DingTalkRobotClientSendTest {

    @Test
    void sendMarkdownPostsSignedRequest() throws Exception {
        AtomicReference<String> queryRef = new AtomicReference<>();
        AtomicReference<String> bodyRef = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/robot/send", exchange -> {
            queryRef.set(exchange.getRequestURI().getQuery());
            byte[] in = exchange.getRequestBody().readAllBytes();
            bodyRef.set(new String(in, StandardCharsets.UTF_8));
            byte[] out = "{\"errcode\":0,\"errmsg\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        int port = server.getAddress().getPort();

        try {
            AlertProperties props = new AlertProperties();
            props.setWebhook("http://127.0.0.1:" + port + "/robot/send?access_token=tok");
            props.setSecret("SECtestsecret");
            props.setTimeoutSeconds(5);
            DingTalkRobotClient client = new DingTalkRobotClient(props, new ObjectMapper());

            boolean ok = client.sendMarkdown("[告警][ERROR] [ums-main] 测试", "### 正文\n> 详情");

            assertTrue(ok, "应发送成功（本地返回 errcode=0）");
            String query = queryRef.get();
            assertTrue(query != null && query.contains("sign=") && query.contains("timestamp="),
                    "URL 应带加签参数，实际: " + query);
            String body = bodyRef.get();
            assertTrue(body != null && body.contains("\"msgtype\":\"markdown\""),
                    "请求体应为 markdown 消息，实际: " + body);
            assertTrue(body.contains("[告警][ERROR]"), "请求体应包含告警标题");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void sendReturnsFalseWhenWebhookMissing() {
        AlertProperties props = new AlertProperties();
        props.setWebhook("");
        DingTalkRobotClient client = new DingTalkRobotClient(props, new ObjectMapper());
        // webhook 为空 → 不投递（静默降级），返回 false
        assertEquals(false, client.sendMarkdown("t", "m"));
    }
}
