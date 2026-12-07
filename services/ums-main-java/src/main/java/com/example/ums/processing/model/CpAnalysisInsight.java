package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * cp_analysis_insight 分析中心卡片级 AI 分析与预测表。
 * card_key + stat_date 唯一：同日重跑靠 input_digest 判缓存，命中零 token。
 */
@TableName("cp_analysis_insight")
public class CpAnalysisInsight {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 卡片标识：market_trend/market_forecast/market_kpi_annotation/competitor_landscape/competitor_card_annotation */
    private String cardKey;
    /** 数据基准日（生成时刻的最新 publish_date） */
    private LocalDate statDate;
    /** 卡片标题（一句话结论） */
    private String headline;
    /** 核心研判（一句话方向性结论） */
    private String judgment;
    /** 分析正文（120-300 字中文） */
    private String analysis;
    /** 预测结构（JSON，趋势/规模预测卡专用） */
    private String forecastJson;
    /** 驱动因素（JSON 字符串数组） */
    private String driversJson;
    /** 风险提示（JSON 字符串数组） */
    private String risksJson;
    /** 建议动作（JSON 字符串数组） */
    private String actionsJson;
    /** 口径标注（JSON [{key,text}]，KPI/竞对卡口径说明） */
    private String annotationsJson;
    /** 输入聚合指纹 SHA-256（缓存命中判据） */
    private String inputDigest;
    /** 生成模型（溯源） */
    private String aiModel;
    /** SUCCESS/FAILED（FAILED 行下次任务自动重试） */
    private String status;
    /** 失败原因摘要（截断 500 字符入库） */
    private String errorSummary;
    /** 最近一次成功生成时间UTC */
    private LocalDateTime generatedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCardKey() { return cardKey; }
    public void setCardKey(String cardKey) { this.cardKey = cardKey; }
    public LocalDate getStatDate() { return statDate; }
    public void setStatDate(LocalDate statDate) { this.statDate = statDate; }
    public String getHeadline() { return headline; }
    public void setHeadline(String headline) { this.headline = headline; }
    public String getJudgment() { return judgment; }
    public void setJudgment(String judgment) { this.judgment = judgment; }
    public String getAnalysis() { return analysis; }
    public void setAnalysis(String analysis) { this.analysis = analysis; }
    public String getForecastJson() { return forecastJson; }
    public void setForecastJson(String forecastJson) { this.forecastJson = forecastJson; }
    public String getDriversJson() { return driversJson; }
    public void setDriversJson(String driversJson) { this.driversJson = driversJson; }
    public String getRisksJson() { return risksJson; }
    public void setRisksJson(String risksJson) { this.risksJson = risksJson; }
    public String getActionsJson() { return actionsJson; }
    public void setActionsJson(String actionsJson) { this.actionsJson = actionsJson; }
    public String getAnnotationsJson() { return annotationsJson; }
    public void setAnnotationsJson(String annotationsJson) { this.annotationsJson = annotationsJson; }
    public String getInputDigest() { return inputDigest; }
    public void setInputDigest(String inputDigest) { this.inputDigest = inputDigest; }
    public String getAiModel() { return aiModel; }
    public void setAiModel(String aiModel) { this.aiModel = aiModel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public LocalDateTime getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(LocalDateTime generatedAt) { this.generatedAt = generatedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
