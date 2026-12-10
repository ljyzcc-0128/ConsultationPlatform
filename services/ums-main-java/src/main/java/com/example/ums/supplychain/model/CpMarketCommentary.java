package com.example.ums.supplychain.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;

/** 行情点评/趋势文本（cp_market_commentary）：正文文章级文本，按 (序列,日期,区域) 保留历史。 */
@TableName("cp_market_commentary")
public class CpMarketCommentary {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 指标序列编码（卓创如 sci99-n2-eastchina） */
    private String seriesCode;

    /** 文章/点评日期 */
    private LocalDate commentDate;

    /** 适用区域（华东） */
    private String region;

    /** 行情点评摘要 */
    private String summary;

    /** 影响当期市场价格变化的关键因素 */
    private String factors;

    /** 趋势预判 */
    private String trend;

    /** 数据来源 */
    private String sourceName;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSeriesCode() { return seriesCode; }
    public void setSeriesCode(String seriesCode) { this.seriesCode = seriesCode; }
    public LocalDate getCommentDate() { return commentDate; }
    public void setCommentDate(LocalDate commentDate) { this.commentDate = commentDate; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getFactors() { return factors; }
    public void setFactors(String factors) { this.factors = factors; }
    public String getTrend() { return trend; }
    public void setTrend(String trend) { this.trend = trend; }
    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }
}
