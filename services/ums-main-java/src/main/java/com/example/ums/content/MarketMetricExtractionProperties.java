package com.example.ums.content;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 「报告/数据集→结构化指标」LLM 抽取通道配置（ums.analysis.market-metric）。
 *
 * <p>依赖 ums.llm 配置（前置条件）；未配置 LLM 或 enabled=false 时抽取任务跳过，
 * 装机趋势/市场规模卡在真实指标抽取完成前为空（无演示兜底）。
 */
@ConfigurationProperties(prefix = "ums.analysis.market-metric")
public class MarketMetricExtractionProperties {

    /** 总开关（UMS_MARKET_METRIC_EXTRACTION_ENABLED） */
    private boolean enabled = true;

    /**
     * 抽取来源信源编码集合（F 层研究/数据集源，见排期#13：T-M01~T-M09）。
     * 仅这些信源的资讯参与指标抽取，贡献装机/价格/预测时间序列。
     */
    private List<String> sources = List.of(
            "INT-11", "INT-13", "INT-14", "INT-18",
            "P-09", "P-10", "P-15", "P-16", "P-18");

    /** 单次任务最多处理的资讯条数（防批量回填 token 风暴，超出部分下轮触发续跑） */
    private int maxNewsPerRun = 30;

    /** 单次 LLM 调用打包的资讯条数上限（一包一次调用，控制上下文长度） */
    private int newsPerCall = 6;

    /** prompt 中单条资讯正文截断（字符，标题+AI 摘要另计） */
    private int maxBodyChars = 2000;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public List<String> getSources() { return sources; }
    public void setSources(List<String> sources) { this.sources = sources; }
    public int getMaxNewsPerRun() { return maxNewsPerRun; }
    public void setMaxNewsPerRun(int maxNewsPerRun) { this.maxNewsPerRun = maxNewsPerRun; }
    public int getNewsPerCall() { return newsPerCall; }
    public void setNewsPerCall(int newsPerCall) { this.newsPerCall = newsPerCall; }
    public int getMaxBodyChars() { return maxBodyChars; }
    public void setMaxBodyChars(int maxBodyChars) { this.maxBodyChars = maxBodyChars; }
}
