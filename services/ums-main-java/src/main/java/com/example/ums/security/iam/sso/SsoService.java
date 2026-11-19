package com.example.ums.security.iam.sso;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.example.ums.security.UserPrincipal;
import com.example.ums.security.iam.IamOrgClient;
import com.example.ums.security.iam.IamUserStore;
import com.example.ums.user.model.CpUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * 晶彩单点登录服务（OAuth 2.0 授权码模式，RFC 6749）。
 *
 * <p>
 * 链路（对应《晶科能源IAM-OAuth2.0单点认证集成文档》方案二 + 第 2 节接口）：
 * <ol>
 * <li>晶彩/OA 入口或业务应用跳转 IAM 授权端点，IAM 颁发一次性 code，
 *     重定向回 /api/auth/sso/callback（文档 2.1 节）</li>
 * <li>本类 POST token_url，表单携带 code + client_id + client_secret + grant_type
 *     + redirect_uri 换 access_token（文档 2.2 节，凭证放表单，网关鉴权头可选透传）</li>
 * <li>POST userinfo_url，表单携带 access_token 换登录用户信息 uid（文档 2.3 节，
 *     token 响应不含用户字段，必须调本接口）；JIP 网关鉴权采用方案二 JWT：
 *     每次请求动态生成网关 JWT 放 Authorization: Bearer 头（鉴权说明 2.2 节）</li>
 * <li>（防越权）如回调携带 target_user_id，必须与 IAM 返回身份一致，否则拒绝</li>
 * <li>查/建本地 cp_user（首次登录默认普通用户 USER 角色，保存用户信息），
 *     返回 UserPrincipal，由 Controller 签发本系统 JWT</li>
 * </ol>
 *
 * <p>
 * 用户信息字段 IAM 可按需配置，字段提取按优先级兼容常见命名（uid 优先）；
 * 联调时若字段对不上，参考《IAM对接问题处理》核对 IAM 后台配置。
 */
@Service
@EnableConfigurationProperties(SsoProperties.class)
@RequiredArgsConstructor
public class SsoService {

    private static final Logger log = LoggerFactory.getLogger(SsoService.class);

    private final SsoProperties props;
    private final IamUserStore userStore;
    private final IamOrgClient iamOrgClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            // 部分网关/IAM 端点会 302，标准浏览器语义下应跟随（不跟随 HTTPS→HTTPS 重定向）
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /**
     * 单点登录主流程：授权码 → access_token → 用户信息（网关 JWT 鉴权）→ 本地账户。
     *
     * @param code         IAM 重定向回的授权码
     * @param targetUserId 待办/消息链接携带的目标用户标识，可为空；非空时必须与 IAM 身份一致
     */
    public UserPrincipal ssoLogin(String code, String targetUserId) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("单点登录未启用");
        }
        if (code == null || code.isBlank()) {
            throw new BadCredentialsException("缺少授权码（code）");
        }
        requireConfigured(props.getTokenUrl(), "ums.security.sso.token-url / UMS_SECURITY_SSO_TOKENURL");
        requireConfigured(props.getClientId(), "ums.security.sso.client-id / UMS_SECURITY_SSO_CLIENTID");
        requireConfigured(props.getClientSecret(), "ums.security.sso.client-secret / UMS_SECURITY_SSO_CLIENTSECRET");
        requireConfigured(props.getCallbackUrl(), "ums.security.sso.callback-url / UMS_SECURITY_SSO_CALLBACKURL");
        // 文档 2.2.4：token 响应不含用户字段，必须调 getUserInfo 才能拿到 uid
        requireConfigured(props.getUserinfoUrl(), "ums.security.sso.userinfo-url / UMS_SECURITY_SSO_USERINFOURL");

        // 1. 授权码换 access_token（文档 2.2 节）
        JsonNode tokenResp = exchangeForAccessToken(code);
        String accessToken = extractField(tokenResp, "access_token", "accessToken", "token");
        if (accessToken == null || accessToken.isBlank()) {
            log.error("token 端点未返回 access_token: {}", safeBrief(tokenResp));
            throw new BadCredentialsException("IAM token 端点响应异常");
        }
        log.info("SSO token 获取成功: token_type={}, expires_in={}, access_token={}",
                extractField(tokenResp, "token_type", "tokenType"),
                extractField(tokenResp, "expires_in", "expiresIn"),
                brief(accessToken));

        // 2. 携带 access_token 调 getUserInfo 换登录用户信息（文档 2.3 节，uid 即登录账号）
        JsonNode info = fetchUserinfo(accessToken);
        log.info("用户信息 getUserInfo={}：" , info);

        String externalId = extractField(info, "uid", "externalId", "user_id", "userId",
                "sub", "employeeId", "id");
        String username = extractField(info, "username", "user_name", "login", "account");
        String displayName = extractField(info, "displayName", "name", "realName", "cn");
        String email = extractField(info, "email", "mail");
        List<String> roles = extractRoles(info);

        // 部门提取（IAM userinfo 可配置返回 ORG_SN/ORG_NAME，多命名兼容）；
        // 部门 id 为空时经 IAM4_Org_getOrg_JWT 按部门名称查询补全（失败降级不阻断登录）
        String department = extractField(info, "ORG_SN", "orgSn", "orgId", "deptId", "departmentId");
        String departmentName = extractField(info, "ORG_NAME", "orgName", "deptName",
                "department", "departmentName");
        if ((department == null || department.isBlank()) && departmentName != null && !departmentName.isBlank()) {
            IamOrgClient.IamOrg org = resolveDepartment(departmentName);
            if (org != null) {
                department = org.orgSn();
                departmentName = org.orgName() != null ? org.orgName() : departmentName;
            }
        }

        if (externalId == null || externalId.isBlank()) {
            externalId = username;
        }
        if (externalId == null || externalId.isBlank()) {
            log.error("IAM userinfo 未返回用户唯一标识: {}", safeBrief(info));
            throw new BadCredentialsException("IAM 未返回用户唯一标识，无法完成登录");
        }
        if (username == null || username.isBlank()) {
            username = externalId;
        }
        // 打印提取到的用户字段（脱敏）与 userinfo 原始字段名，便于联调核对 IAM 配置
        log.info("SSO 用户信息提取: externalId={}, username={}, displayName={}, email={}, roles={}, userinfo字段={}",
                externalId, username, displayName, email, roles, safeBrief(info));

        // 3. 一致性校验（防越权）：从晶彩待办/消息通知跳入时，链接携带的
        // target_user_id 必须与 IAM 返回身份一致，不一致即拒绝访问
        if (targetUserId != null && !targetUserId.isBlank()) {
            boolean match = targetUserId.equals(externalId)
                    || targetUserId.equals(username)
                    || (email != null && targetUserId.equalsIgnoreCase(email));
            if (!match) {
                log.warn("SSO 用户一致性校验失败: target_user_id={} iam_identity={}",
                        targetUserId, externalId);
                throw new BadCredentialsException("用户身份不一致，拒绝访问");
            }
        }

        // 4. 查/建本地账户 + 状态检查
        CpUser user = userStore.findOrCreate(externalId, username, displayName, email, roles,
                props.isAutoProvision(), props.getDefaultRoles(), department, departmentName);
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BadCredentialsException("用户已禁用");
        }

        log.info("SSO login success: externalId={} username={}", externalId, user.getUsername());

        return new UserPrincipal(
                user.getUserId(),
                user.getUsername(),
                user.getDisplayName(),
                userStore.parseRoles(user.getRoles()),
                user.getProvider(),
                user.getExternalId());
    }

    /**
     * 联调旁路登录（仅 debug-bypass=true 时由回调调用）：
     * 跳过 IAM 交互，直接以固定测试账号查/建 cp_user 并签发会话。
     */
    public UserPrincipal debugLogin() {
        CpUser user = userStore.findOrCreate("DEBUG_TEST_USER", "debug_test", "联调测试用户",
                null, List.of("USER", "ADMIN"), true, props.getDefaultRoles());
        log.warn("SSO 联调旁路登录（未经过 IAM 校验）: username={}", user.getUsername());
        return new UserPrincipal(
                user.getUserId(),
                user.getUsername(),
                user.getDisplayName(),
                userStore.parseRoles(user.getRoles()),
                user.getProvider(),
                user.getExternalId());
    }

    /**
     * 步骤 1：POST token_url 换 access_token（文档 2.2 节）。
     * 表单固定携带 grant_type / code / redirect_uri / client_id / client_secret
     * （文档要求凭证放表单，无 BASIC 头方式）；token 端点（路由无鉴权后缀）联调验证
     * 无需网关鉴权头，且 OAuth 端点可能把 Authorization 误读为 Basic 认证，故不带。
     */
    private JsonNode exchangeForAccessToken(String code) {
        String form = new StringBuilder("grant_type=authorization_code")
                .append("&code=").append(urlEncode(code))
                .append("&redirect_uri=").append(urlEncode(orEmpty(props.getCallbackUrl())))
                .append("&client_id=").append(urlEncode(orEmpty(props.getClientId())))
                .append("&client_secret=").append(urlEncode(orEmpty(props.getClientSecret())))
                .toString();

        log.info("SSO token 端点请求: url={}, form={}", props.getTokenUrl(), maskForm(form));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(props.getTokenUrl()))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();

        return executeForJson(request, "token 端点");
    }

    /**
     * 步骤 2：POST userinfo_url 换登录用户信息（文档 2.3 节，方案二 JWT 网关鉴权）。
     * 调用方式为 POST + application/x-www-form-urlencoded，access_token 放表单；
     * JIP 网关 JWT 每次动态生成放 Authorization: Bearer 头（鉴权说明 2.2 节）。
     */
    private JsonNode fetchUserinfo(String accessToken) {
        String form = "access_token=" + urlEncode(accessToken);

        log.info("SSO userinfo 端点请求: url={}, form=access_token={}",
                props.getUserinfoUrl(), brief(accessToken));

        HttpRequest.Builder rb = HttpRequest.newBuilder()
                .uri(URI.create(props.getUserinfoUrl()))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json");
        applyGatewayAuth(rb, "userinfo 端点");

        HttpRequest request = rb
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        return executeForJson(request, "userinfo 端点");
    }

    /**
     * JIP 网关鉴权（《晶科能源JIP-接口鉴权说明》第 2 节）：
     * <ul>
     * <li>JWT —— 内网推荐方式：每次请求动态生成网关 JWT 放入 Authorization: Bearer 头
     *     （iss=租户 jwtKey，iat=now，nbf=now-5min，exp=now+5min，HMAC256 签名）</li>
     * <li>NONE —— 不做动态生成：gateway-authorization 静态透传
     *     （KeyAuth-Header，或手工验证用的 HMAC 签名串 + date 头）</li>
     * </ul>
     */
    private void applyGatewayAuth(HttpRequest.Builder builder, String endpointName) {
        if (props.getGatewayAuthMode() == SsoProperties.GatewayAuthMode.JWT) {
            String jwt = generateGatewayJwt();
            log.info("SSO 网关鉴权[{}]: JWT 模式, iss={}, Authorization: Bearer {}",
                    endpointName, props.getGatewayUsername(), brief(jwt));
            builder.header("Authorization", "Bearer " + jwt);
            return;
        }
        String auth = props.getGatewayAuthorization();
        if (auth != null && !auth.isBlank()) {
            log.info("SSO 网关鉴权[{}]: 静态透传 Authorization={}", endpointName, brief(auth));
            builder.header("Authorization", auth.trim());
        }
        String date = props.getGatewayDateHeader();
        if (date != null && !date.isBlank()) {
            log.info("SSO 网关鉴权[{}]: 附带 date 头={}", endpointName, date.trim());
            builder.header("date", date.trim());
        }
        if ((auth == null || auth.isBlank()) && (date == null || date.isBlank())) {
            log.info("SSO 网关鉴权[{}]: 未配置（NONE 且无静态头），请求不携带网关鉴权头", endpointName);
        }
    }

    /**
     * 动态生成 JIP 网关 JWT（鉴权说明 2.2.2 节示例）：
     * iss=租户 jwtKey，iat=当前时间，nbf=当前时间-5min，exp=当前时间+5min，HMAC256(secret)。
     * token 有效期仅 5 分钟且网关校验 nbf，故每次请求都重新生成，不做缓存。
     */
    private String  generateGatewayJwt() {
        String jwtKey = props.getGatewayUsername();
        String secret = props.getGatewaySecret();
        if (jwtKey == null || jwtKey.isBlank() || secret == null || secret.isBlank()) {
            throw new BadCredentialsException(
                    "网关 JWT 鉴权配置缺失：需设置 gateway-username / gateway-secret"
                            + "（环境变量 UMS_SECURITY_SSO_GATEWAYUSERNAME / UMS_SECURITY_SSO_GATEWAYSECRET）");
        }
        java.util.Date now = new java.util.Date();
        long fiveMinutes = Duration.ofMinutes(5).toMillis();
        return JWT.create()
                .withIssuer(jwtKey)
                .withIssuedAt(now)
                .withNotBefore(new java.util.Date(now.getTime() - fiveMinutes))
                .withExpiresAt(new java.util.Date(now.getTime() + fiveMinutes))
                .sign(Algorithm.HMAC256(secret));
    }

    /** 执行 HTTP 请求并解析 JSON；非 2xx 抛出带状态码的认证异常 */
    private JsonNode executeForJson(HttpRequest request, String endpointName) {
        String url = request.uri().toString();
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.error("SSO {} 调用失败: url={}, status={}, body={}",
                        endpointName, url, response.statusCode(), response.body());
                throw new BadCredentialsException("IAM " + endpointName + " 调用失败: HTTP "
                        + response.statusCode());
            }
            // 成功也打印完整返回报文（不脱敏，便于联调时直接复制核对 IAM/网关实际响应结构）
            log.info("SSO {} 响应: url={}, status={}, body={}",
                    endpointName, url, response.statusCode(), response.body());
            // 兼容 {"code":0,"data":{...}} / {"result":{...}} 网关包装结构（文档裸响应为 {"ret":0,"uid":...}）
            JsonNode json = objectMapper.readTree(response.body());
            if (json.isObject()) {
                for (String wrapper : List.of("data", "result")) {
                    JsonNode inner = json.path(wrapper);
                    if (inner.isObject() && hasAnyField(inner, "uid", "id", "sub", "userId", "user_id",
                            "username", "employeeId", "externalId")) {
                        return inner;
                    }
                }
            }
            return json;
        } catch (BadCredentialsException e) {
            throw e;
        } catch (Exception e) {
            log.error("SSO {} 调用异常: url={}", endpointName, url, e);
            throw new BadCredentialsException("IAM " + endpointName + " 调用异常: " + e.getMessage());
        }
    }

    /**
     * 部门 id 为空时按部门名称调 IAM 组织同步接口（IAM4_Org_getOrg_JWT）补全。
     * 未配置或调用失败仅 warn 降级（部门缺失不影响登录），下次登录会再尝试。
     */
    private com.example.ums.security.iam.IamOrgClient.IamOrg resolveDepartment(String orgName) {
        if (!iamOrgClient.isConfigured()) {
            log.warn("IAM 组织同步接口未配置（ums.security.iam-org.*），跳过部门补全: {}", orgName);
            return null;
        }
        try {
            com.example.ums.security.iam.IamOrgClient.IamOrg org = iamOrgClient.findByName(orgName);
            if (org == null) {
                log.warn("IAM 组织接口未查到部门: {}（请核对 userinfo 部门名称与 IAM 组织数据）", orgName);
            }
            return org;
        } catch (Exception e) {
            log.warn("IAM 组织同步接口调用失败，部门补全降级跳过: {}", orgName, e);
            return null;
        }
    }

    /** 从 JSON 按优先级提取字段值 */
    private String extractField(JsonNode json, String... fieldNames) {
        for (String field : fieldNames) {
            JsonNode node = json.path(field);
            if (!node.isMissingNode() && !node.isNull() && !node.asText().isBlank()) {
                return node.asText();
            }
        }
        return null;
    }

    private boolean hasAnyField(JsonNode json, String... fieldNames) {
        for (String field : fieldNames) {
            JsonNode node = json.path(field);
            if (!node.isMissingNode() && !node.isNull() && !node.asText().isBlank()) {
                return true;
            }
        }
        return false;
    }

    /** 提取角色列表；无则返回空（由 IamUserStore 回退默认角色） */
    private List<String> extractRoles(JsonNode json) {
        JsonNode rolesNode = json.path("roles");
        if (rolesNode.isArray() && rolesNode.size() > 0) {
            try {
                return objectMapper.treeToValue(rolesNode,
                        new com.fasterxml.jackson.core.type.TypeReference<>() {
                        });
            } catch (Exception e) {
                log.warn("解析 IAM roles 失败", e);
            }
        }
        return List.of();
    }

    private String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** 配置项缺失时给出可定位的报错（联调排错指南 6.2 第 4/5 步） */
    private void requireConfigured(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new BadCredentialsException("单点登录配置缺失：" + name);
        }
    }

    private String orEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 日志脱敏：只保留节点字段名，不打印完整用户信息 */
    private String safeBrief(JsonNode json) {
        try {
            List<String> fields = new java.util.ArrayList<>();
            json.fieldNames().forEachRemaining(fields::add);
            return "fields=" + fields;
        } catch (Exception e) {
            return "(unparseable)";
        }
    }

    /** 掩去表单串中 client_secret 的值 */
    private String maskForm(String form) {
        return form.replaceAll("(client_secret=)([^&]{0,6})[^&]*", "$1$2***");
    }

    /** 敏感值摘要：保留前 6 位 + ***，空值显式标注 */
    private String brief(String secret) {
        if (secret == null || secret.isBlank()) {
            return "(empty)";
        }
        return secret.length() <= 6 ? "***" : secret.substring(0, 6) + "***";
    }
}
