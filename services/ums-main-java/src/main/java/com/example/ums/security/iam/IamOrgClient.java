package com.example.ums.security.iam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;

/**
 * IAM 组织同步客户端（IAM4_Org_getOrg_JWT，数据同步接口 2.1.1）。
 *
 * <p>登录时用户部门 id（ORG_SN）为空，若 userinfo 携带部门名称，则按名称查询组织
 * 补全部门编码与规范名称（ORG_SN/ORG_NAME/ORG_NAME_PATH），供晶彩卡片按部门推送。
 *
 * <p>鉴权：Authorization: Bearer &lt;网关 JWT&gt; + uim-login-user-id: &lt;token&gt;。
 * token 由 IAM4_Sys_getToken 接口换取（30 分钟有效，客户端缓存 25 分钟）。
 * 网关 JWT 与 SsoService 同款 HS256 动态签发（5 分钟有效，数据同步接口组独立凭据）。
 *
 * <p>调用失败抛 IllegalStateException，由登录链路 catch 降级（不阻断登录）。
 */
@Component
public class IamOrgClient {

    private static final Logger log = LoggerFactory.getLogger(IamOrgClient.class);

    private final IamOrgProperties props;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    /** token 缓存（msg 有效期 30 分钟，缓存 25 分钟） */
    private volatile String cachedToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    public IamOrgClient(IamOrgProperties props, RestClient.Builder builder, ObjectMapper objectMapper) {
        this.props = props;
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
    }

    /** IAM 组织信息（IAM4_Org_getOrg_JWT 返回的 page 数组元素） */
    public record IamOrg(String orgSn, String orgName, String orgNamePath, String status) {
    }

    /** 配置是否可用（未配置时登录链路 warn 跳过，不发起请求） */
    public boolean isConfigured() {
        return props.isEnabled() && !isBlank(props.getUsername()) && !isBlank(props.getPassword())
                && !isBlank(props.getGatewayUsername()) && !isBlank(props.getGatewaySecret());
    }

    /** 按组织名称精确查询（NAME，登录补部门场景） */
    public IamOrg findByName(String orgName) {
        return fetchOrg(Map.of("NAME", orgName));
    }

    /** 按组织编码精确查询（SN） */
    public IamOrg findBySn(String orgSn) {
        return fetchOrg(Map.of("SN", orgSn));
    }

    private IamOrg fetchOrg(Map<String, String> body) {
        JsonNode resp = post(props.getOrgUrl(), body, true);
        JsonNode page = resp.path("page");
        if (!page.isArray() || page.isEmpty()) {
            return null;
        }
        JsonNode org = page.get(0);
        return new IamOrg(
                text(org, "ORG_SN"),
                text(org, "ORG_NAME"),
                text(org, "ORG_NAME_PATH"),
                text(org, "STATUS"));
    }

    private JsonNode post(String url, Map<String, String> body, boolean withLoginUserHeader) {
        return restClient.post()
                .uri(url)
                .headers(h -> {
                    h.setBearerAuth(gatewayJwt());
                    if (withLoginUserHeader) {
                        h.set("uim-login-user-id", token());
                    }
                    h.set("Content-Type", "application/json");
                })
                .body(body)
                .retrieve()
                .body(JsonNode.class);
    }

    /**
     * 网关 JWT：IAM 分配凭据 HS256 签发，5 分钟有效（与 SsoService#generateGatewayJwt
     * 完全同款：iss + iat + nbf + exp，不带 sub）。
     */
    private String gatewayJwt() {
        SecretKey key = Keys.hmacShaKeyFor(props.getGatewaySecret().getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(props.getGatewayUsername())
                .issuedAt(Date.from(now))
                .notBefore(Date.from(now.minus(5, ChronoUnit.MINUTES)))
                .expiration(Date.from(now.plus(5, ChronoUnit.MINUTES)))
                .signWith(key)
                .compact();
    }

    /** 数据同步 token：先查缓存，过期则调 IAM4_Sys_getToken 换新 */
    private synchronized String token() {
        if (cachedToken != null && Instant.now().isBefore(tokenExpiresAt)) {
            return cachedToken;
        }
        JsonNode resp = post(props.getTokenUrl(),
                Map.of("username", props.getUsername(), "password", props.getPassword()), false);
        String token = resp.path("msg").asText(null);
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("IAM token 接口未返回有效 token: " + resp);
        }
        cachedToken = token;
        tokenExpiresAt = Instant.now().plus(25, ChronoUnit.MINUTES);
        log.info("IAM 数据同步 token 已刷新，缓存至 {}", tokenExpiresAt);
        return token;
    }

    private String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
