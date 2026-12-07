package com.example.ums.content;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 分析中心卡片级 AI 分析与预测配置（ums.analysis.insight）。
 * 依赖 ums.llm 配置；未配置 LLM 或 enabled=false 时生成任务跳过，
 * 查询接口对应字段返回 null，前端回退静态文案。
 */
@ConfigurationProperties(prefix = "ums.analysis.insight")
public class AnalysisInsightProperties {

    /** 总开关（UMS_ANALYSIS_INSIGHT_ENABLED） */
    private boolean enabled = true;

    /** 市场页卡片输入所用的时间窗口（与页面一致，默认 90d） */
    private String marketRange = "90d";

    /** 竞品页卡片输入所用的时间窗口（与页面一致，默认 30d） */
    private String competitorRange = "30d";

    /** prompt 用户输入截断（字符，控制 token 成本） */
    private int maxInputChars = 8000;

    /** 预测条目 / 情景 / 列表类字段数量上限（防 LLM 超量输出） */
    private int maxListItems = 8;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getMarketRange() { return marketRange; }
    public void setMarketRange(String marketRange) { this.marketRange = marketRange; }
    public String getCompetitorRange() { return competitorRange; }
    public void setCompetitorRange(String competitorRange) { this.competitorRange = competitorRange; }
    public int getMaxInputChars() { return maxInputChars; }
    public void setMaxInputChars(int maxInputChars) { this.maxInputChars = maxInputChars; }
    public int getMaxListItems() { return maxListItems; }
    public void setMaxListItems(int maxListItems) { this.maxListItems = maxListItems; }
}
