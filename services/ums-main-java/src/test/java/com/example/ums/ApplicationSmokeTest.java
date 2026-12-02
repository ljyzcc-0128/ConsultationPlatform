package com.example.ums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 集成冒烟测试：启动完整 Spring 上下文（默认 local profile，连接本地 MySQL cp_news），
 * 覆盖核心链路：健康检查 → 登录 → 鉴权 → 公开接口 → 统一响应包装格式。
 * 前置条件：本地 MySQL 已就绪（root/root1234@cp_news），Flyway 迁移幂等。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
class ApplicationSmokeTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private org.springframework.test.web.servlet.MockMvc mockMvc;

    private String login(String credential) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, String>> req = new HttpEntity<>(
                Map.of("username", "admin", "credential", credential), headers);
        return restTemplate.postForEntity("/api/auth/login", req, String.class).getBody();
    }

    @Test
    @DisplayName("健康检查：/actuator/health UP")
    void healthUp() {
        ResponseEntity<String> res = restTemplate.getForEntity("/actuator/health", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    @DisplayName("正确凭证登录成功，响应经统一包装为 {code, message, data}")
    void loginSuccessWrapped() {
        String body = login("Admin@123");
        assertThat(body).isNotNull();
        assertThat(body).contains("\"code\":\"OK\"");
        assertThat(body).contains("\"token\":");
    }

    @Test
    @DisplayName("错误凭证登录失败返回 401（错误响应不包装）")
    void loginFailure401() {
        // TestRestTemplate（HttpURLConnection）无法读取 POST 401 响应体，改用 MockMvc 验证
        org.springframework.test.web.servlet.MockMvc mvc = mockMvc;
        try {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"admin\",\"credential\":\"wrong\"}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .status().isUnauthorized())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.error").exists());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        assertThat(true).isTrue();
    }

    @Test
    @DisplayName("公开接口时间线 200 且成功响应被包装")
    void timelinePublicWrapped() {
        ResponseEntity<String> res = restTemplate.getForEntity("/api/news?limit=1", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).contains("\"code\":\"OK\"");
    }

    @Test
    @DisplayName("未登录访问受保护接口返回 401")
    void protectedEndpointRequiresAuth() {
        ResponseEntity<String> res = restTemplate.getForEntity("/api/me/subscriptions", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(401);
        assertThat(res.getBody()).contains("\"error\"");
    }

    @Test
    @DisplayName("带 token 访问订阅列表 200（登录态贯通）")
    void authenticatedRequestSucceeds() {
        String loginBody = login("Admin@123");
        String token = com.fasterxml.jackson.databind.ObjectMapper
                .class.getName().isEmpty() ? null : extractToken(loginBody);
        assertThat(token).isNotBlank();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> res = restTemplate.exchange(
                "/api/me/subscriptions", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).contains("\"code\":\"OK\"");
    }

    /** 从包装响应中提取 data.token */
    private String extractToken(String loginBody) {
        try {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var root = mapper.readTree(loginBody);
            return root.path("data").path("token").asText(null);
        } catch (Exception e) {
            return null;
        }
    }
}
