package com.example.ums.security.iam;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * IAM 数据同步（组织接口 IAM4_Org_getOrg_JWT）配置。
 *
 * <p>用途：登录（SSO/IAM userinfo）未携带部门 id（ORG_SN）时，按部门名称调用
 * 组织同步接口补全用户部门；推送晶彩卡片时按部门（市场部/产品部/供应链）分组。
 *
 * <p>鉴权（见《晶科能源IAM-数据同步接口文档》2.1.1 与《获取平台授权token文档》）：
 * Authorization: Bearer &lt;网关 JWT&gt;（IAM 分配的 gateway-username/secret 签发，5 分钟有效）
 * + uim-login-user-id: &lt;token&gt;（IAM4_Sys_getToken 接口用 IAM 应用账密换取，30 分钟有效）。
 *
 * <p>username/password 为 IAM 侧为数据同步申请的应用账号（非个人账号）；
 * 网关凭据与 SSO 的网关配置独立（数据同步接口组）。未配置时登录链路按 warn 降级，不阻断登录。
 */
@ConfigurationProperties(prefix = "ums.security.iam-org")
public class IamOrgProperties {

    /** 是否启用组织接口补全（username/password/gateway 配置齐全才有实际意义） */
    private boolean enabled = false;

    /** 获取 token 接口（IAM4_Sys_getToken_JWT/1.0.0，body 为应用账号/密码） */
    private String tokenUrl = "https://jiptest.jinkosolar.com/JIP/IAM/IAM4_Sys_getToken_JWT/1.0.0";

    /** 组织同步接口（2.1.1 IAM4_Org_getOrg_JWT） */
    private String orgUrl = "https://jiptest.jinkosolar.com/JIP/IAM/IAM4_Org_getOrg_JWT";

    /** IAM 分配的数据同步应用账号 */
    private String username;

    /** IAM 分配的数据同步应用密码（仅环境变量 UMS_SECURITY_IAMORG_PASSWORD） */
    private String password;

    /** 网关 JWT：IAM 分配的 jwt 用户名（数据同步接口组） */
    private String gatewayUsername;

    /** 网关 JWT：密钥（仅环境变量 UMS_SECURITY_IAMORG_GATEWAYSECRET） */
    private String gatewaySecret;

    /** 调用超时秒数 */
    private int timeoutSeconds = 10;

    // --- getters / setters ---

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getTokenUrl() { return tokenUrl; }
    public void setTokenUrl(String tokenUrl) { this.tokenUrl = tokenUrl; }
    public String getOrgUrl() { return orgUrl; }
    public void setOrgUrl(String orgUrl) { this.orgUrl = orgUrl; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getGatewayUsername() { return gatewayUsername; }
    public void setGatewayUsername(String gatewayUsername) { this.gatewayUsername = gatewayUsername; }
    public String getGatewaySecret() { return gatewaySecret; }
    public void setGatewaySecret(String gatewaySecret) { this.gatewaySecret = gatewaySecret; }
    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
}
