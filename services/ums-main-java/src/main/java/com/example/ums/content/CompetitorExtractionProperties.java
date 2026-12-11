package com.example.ums.content;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 竞对事件 AI 自动抽取管道配置（ums.analysis.competitor-extraction）。
 *
 * <p>依赖 ums.llm 配置（前置条件）；未配置 LLM 或 enabled=false 时抽取任务跳过，
 * 竞品页与首页竞对 KPI 在真实事件抽取完成前为空（无演示兜底）。
 */
@ConfigurationProperties(prefix = "ums.analysis.competitor-extraction")
public class CompetitorExtractionProperties {

    /** 总开关（UMS_COMPETITOR_EXTRACTION_ENABLED） */
    private boolean enabled = true;

    /** 置信度低于该值的抽取结果标记 PENDING（待人工确认），不直接发布 */
    private double minConfidence = 0.6;

    /** 单次任务最多处理的新闻条数（防批量重建当日的 token 风暴，超出部分下轮触发续跑） */
    private int maxNewsPerRun = 30;

    /** 单次 LLM 调用打包的新闻条数上限（一包一次调用，控制上下文长度） */
    private int newsPerCall = 12;

    /** prompt 中单条新闻正文截断（字符，标题+AI 摘要另计） */
    private int maxBodyChars = 1000;

    /** 标题相似度去重回溯窗口（天），覆盖演示数据与真实事件 */
    private int dedupWindowDays = 90;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public double getMinConfidence() { return minConfidence; }
    public void setMinConfidence(double minConfidence) { this.minConfidence = minConfidence; }
    public int getMaxNewsPerRun() { return maxNewsPerRun; }
    public void setMaxNewsPerRun(int maxNewsPerRun) { this.maxNewsPerRun = maxNewsPerRun; }
    public int getNewsPerCall() { return newsPerCall; }
    public void setNewsPerCall(int newsPerCall) { this.newsPerCall = newsPerCall; }
    public int getMaxBodyChars() { return maxBodyChars; }
    public void setMaxBodyChars(int maxBodyChars) { this.maxBodyChars = maxBodyChars; }
    public int getDedupWindowDays() { return dedupWindowDays; }
    public void setDedupWindowDays(int dedupWindowDays) { this.dedupWindowDays = dedupWindowDays; }
}
