package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * cp_analysis_daily 分析中心维度每日 AI 综述表。
 * 每日任务按维度生成：stat_date + dimension 唯一，同日重跑靠 source_digest 判缓存。
 */
@TableName("cp_analysis_daily")
public class CpAnalysisDaily {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 统计日（生成时的最新 publish_date） */
    private LocalDate statDate;
    /** 维度：政策与合规/市场规模与趋势/行业与竞品/项目与机会 */
    private String dimension;
    /** 维度导语（AI 生成，120-200 字中文） */
    private String summary;
    /** 关键洞察（JSON 字符串数组，3-5 条） */
    private String keyInsights;
    /** 重点关注项（JSON 字符串数组，3-4 条） */
    private String focusItems;
    /** 态势判断（方向性结论+依据，AI 生成） */
    private String judgment;
    /** 行动建议（JSON 字符串数组，3-4 条下一步动作与方向） */
    private String actions;
    /** 生成时该维度当日资讯条数 */
    private Integer newsCount;
    /** 输入资讯 articleId 集合 SHA-256（缓存命中判据） */
    private String sourceDigest;
    /** SUCCESS/FAILED（FAILED 行下次任务自动重试） */
    private String status;
    /** 生成模型（溯源） */
    private String aiModel;
    /** 失败原因摘要（截断 500 字符入库） */
    private String errorSummary;
    /** 最近一次成功生成时间UTC */
    private LocalDateTime generatedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public LocalDate getStatDate() { return statDate; }
    public void setStatDate(LocalDate statDate) { this.statDate = statDate; }
    public String getDimension() { return dimension; }
    public void setDimension(String dimension) { this.dimension = dimension; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getKeyInsights() { return keyInsights; }
    public void setKeyInsights(String keyInsights) { this.keyInsights = keyInsights; }
    public String getFocusItems() { return focusItems; }
    public void setFocusItems(String focusItems) { this.focusItems = focusItems; }
    public String getJudgment() { return judgment; }
    public void setJudgment(String judgment) { this.judgment = judgment; }
    public String getActions() { return actions; }
    public void setActions(String actions) { this.actions = actions; }
    public Integer getNewsCount() { return newsCount; }
    public void setNewsCount(Integer newsCount) { this.newsCount = newsCount; }
    public String getSourceDigest() { return sourceDigest; }
    public void setSourceDigest(String sourceDigest) { this.sourceDigest = sourceDigest; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getAiModel() { return aiModel; }
    public void setAiModel(String aiModel) { this.aiModel = aiModel; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public LocalDateTime getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(LocalDateTime generatedAt) { this.generatedAt = generatedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
