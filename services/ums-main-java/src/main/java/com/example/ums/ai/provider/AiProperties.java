package com.example.ums.ai.provider;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 供应商配置（全部环境变量可覆盖，key 不入代码仓库——ADR-04/ADR-10）。
 */
@ConfigurationProperties(prefix = "ums.ai")
public class AiProperties {

    /** 总开关：false 时消费链路直接 SKIPPED */
    private boolean enabled = true;

    /** 公司 AI 网关 AppKey；为空视为未接入（SKIPPED 放行，AI-004 不阻断采集） */
    private String apiKey = "";

    /** OpenAI 兼容端点（公司 AI 网关） */
    private String baseUrl = "https://ai.ctaigw.cn/v1";

    /** 临时用千问（glm-5.3 网关未开通）；开通后改回 glm-5.3，环境变量 UMS_AI_MODEL 可覆盖 */
    private String model = "qwen4-max";

    private int timeoutSeconds = 60;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
}
