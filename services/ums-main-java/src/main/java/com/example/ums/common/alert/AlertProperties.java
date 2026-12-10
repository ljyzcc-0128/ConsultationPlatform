package com.example.ums.common.alert;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 统一钉钉群告警通道配置（ums.alert.*）。
 *
 * <p>投递目标为钉钉群「自定义机器人 Webhook」（加签方式），与 Python 爬虫服务共用同一
 * webhook，通过标题前缀（[ums-main] / [ums-crawler]）区分来源。
 *
 * <p>多环境隔离：生产开启（UMS_ALERT_ENABLED=true）、开发 / 本地默认关闭；
 * webhook 与加签密钥仅通过环境变量注入，不进代码与仓库。
 */
@ConfigurationProperties(prefix = "ums.alert")
public class AlertProperties {

    /** 告警总开关（prod 开，dev/local 关） */
    private boolean enabled = false;

    /** 群机器人 Webhook 地址（仅环境变量 UMS_ALERT_WEBHOOK） */
    private String webhook;

    /** 加签密钥（仅环境变量 UMS_ALERT_SECRET；为空时不加签） */
    private String secret;

    /** 触发级别（默认 ERROR：仅 ERROR 及以上日志触发告警） */
    private String level = "ERROR";

    /** 全局每分钟发送上限（钉钉群机器人限 20 条/分钟，留冗余取 15） */
    private int rateLimitPerMinute = 15;

    /** 相同指纹去重窗口（秒）：窗口内同指纹告警只发一次 */
    private int dedupWindowSeconds = 60;

    /** 堆栈截断行数 */
    private int stackLines = 15;

    /** 发送超时秒数 */
    private int timeoutSeconds = 5;

    /** 告警标题中的环境标识（如 prod / test）；为空时取当前激活的 Spring profile */
    private String env;

    // --- getters / setters ---

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getWebhook() { return webhook; }
    public void setWebhook(String webhook) { this.webhook = webhook; }

    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }

    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }

    public int getRateLimitPerMinute() { return rateLimitPerMinute; }
    public void setRateLimitPerMinute(int rateLimitPerMinute) { this.rateLimitPerMinute = rateLimitPerMinute; }

    public int getDedupWindowSeconds() { return dedupWindowSeconds; }
    public void setDedupWindowSeconds(int dedupWindowSeconds) { this.dedupWindowSeconds = dedupWindowSeconds; }

    public int getStackLines() { return stackLines; }
    public void setStackLines(int stackLines) { this.stackLines = stackLines; }

    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }

    public String getEnv() { return env; }
    public void setEnv(String env) { this.env = env; }
}
