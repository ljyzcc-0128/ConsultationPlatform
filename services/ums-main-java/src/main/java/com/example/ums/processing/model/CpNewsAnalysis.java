package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * cp_news_analysis 政策与影响分析表（1:1，AI 加工后填充）。
 * AI v2 策略写入 region/dimension/coreViews/impact/opportunity/importanceScore(0-100)；
 * 旧政策字段（policyStatus 等）保留历史数据，AI v2 不再写入。
 */
@TableName("cp_news_analysis")
public class CpNewsAnalysis {

    @TableId
    private String newsId;

    /** 区域（AI v2）：中东/拉美/北美/欧洲/中国/亚太 */
    private String region;
    /** 分析维度（AI v2）：政策与合规/市场规模与趋势/行业与竞品/项目与机会 */
    private String dimension;
    /** 核心观点（JSON 字符串数组，2-4 条） */
    private String coreViews;
    /** 影响判断 */
    private String impact;
    /** 潜在机会 */
    private String opportunity;
    private String policyStatus;
    private String policyName;
    /** 发布机构（JSON 数组文本，如 ["国家能源局","国家发改委"]），AI 加工后填充 */
    private String issuingAuthority;
    private LocalDate effectiveDate;
    private String bessRelevance;
    private String jinkoEssRelevance;
    private Integer importanceScore;
    private String aiModel;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public String getNewsId() { return newsId; }
    public void setNewsId(String newsId) { this.newsId = newsId; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getDimension() { return dimension; }
    public void setDimension(String dimension) { this.dimension = dimension; }
    public String getCoreViews() { return coreViews; }
    public void setCoreViews(String coreViews) { this.coreViews = coreViews; }
    public String getImpact() { return impact; }
    public void setImpact(String impact) { this.impact = impact; }
    public String getOpportunity() { return opportunity; }
    public void setOpportunity(String opportunity) { this.opportunity = opportunity; }
    public String getPolicyStatus() { return policyStatus; }
    public void setPolicyStatus(String policyStatus) { this.policyStatus = policyStatus; }
    public String getPolicyName() { return policyName; }
    public void setPolicyName(String policyName) { this.policyName = policyName; }
    public String getIssuingAuthority() { return issuingAuthority; }
    public void setIssuingAuthority(String issuingAuthority) { this.issuingAuthority = issuingAuthority; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public void setEffectiveDate(LocalDate effectiveDate) { this.effectiveDate = effectiveDate; }
    public String getBessRelevance() { return bessRelevance; }
    public void setBessRelevance(String bessRelevance) { this.bessRelevance = bessRelevance; }
    public String getJinkoEssRelevance() { return jinkoEssRelevance; }
    public void setJinkoEssRelevance(String jinkoEssRelevance) { this.jinkoEssRelevance = jinkoEssRelevance; }
    public Integer getImportanceScore() { return importanceScore; }
    public void setImportanceScore(Integer importanceScore) { this.importanceScore = importanceScore; }
    public String getAiModel() { return aiModel; }
    public void setAiModel(String aiModel) { this.aiModel = aiModel; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
