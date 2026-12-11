package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * cp_market_metric 市场指标时序实体（MyBatis-Plus 映射，分析中心装机/价格/预测真实基线）。
 *
 * <p>两条写入路径：
 * <ul>
 * <li>爬虫直推（/internal/ingest kind=market_metric）：news_id 为空</li>
 * <li>「报告/数据集→结构化指标」LLM 抽取通道（排期#13）：news_id 关联 cp_news 溯源，
 *     并按 news_id 判幂等</li>
 * </ul>
 * crawled_at/created_at/updated_at 由数据库默认值维护，不映射写入。
 */
@TableName("cp_market_metric")
public class CpMarketMetric {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 区域（normalizeRegion 同口径；全球用 global） */
    private String region;

    /** 细分（大储/工商储/户储；全市场口径为空串） */
    private String segment;

    /** 指标编码：installed_gwh / price_usd_kwh / forecast_gwh */
    private String metricCode;

    /** 期间：YYYY 或 YYYY-MM */
    private String period;

    private BigDecimal value;

    /** 单位：GWh / USD_per_kWh（与 metric_code 对应） */
    private String unit;

    /** 方向：up/down/flat（可选，无则空串） */
    private String direction;

    private Integer isForecast;

    /** 信源编码（INT-11 / P-09 等） */
    private String sourceCode;

    private String sourceUrl;

    /** 溯源资讯 article_id（LLM 抽取通道写入；爬虫直推为空） */
    private String newsId;

    private Integer isDemo;

    /** 采集/入库时间 UTC（DB 默认维护） */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime crawledAt;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getSegment() { return segment; }
    public void setSegment(String segment) { this.segment = segment; }
    public String getMetricCode() { return metricCode; }
    public void setMetricCode(String metricCode) { this.metricCode = metricCode; }
    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }
    public BigDecimal getValue() { return value; }
    public void setValue(BigDecimal value) { this.value = value; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public Integer getIsForecast() { return isForecast; }
    public void setIsForecast(Integer isForecast) { this.isForecast = isForecast; }
    public String getSourceCode() { return sourceCode; }
    public void setSourceCode(String sourceCode) { this.sourceCode = sourceCode; }
    public String getSourceUrl() { return sourceUrl; }
    public void setSourceUrl(String sourceUrl) { this.sourceUrl = sourceUrl; }
    public String getNewsId() { return newsId; }
    public void setNewsId(String newsId) { this.newsId = newsId; }
    public Integer getIsDemo() { return isDemo; }
    public void setIsDemo(Integer isDemo) { this.isDemo = isDemo; }
    public LocalDateTime getCrawledAt() { return crawledAt; }
    public void setCrawledAt(LocalDateTime crawledAt) { this.crawledAt = crawledAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
