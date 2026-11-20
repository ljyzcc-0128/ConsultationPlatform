package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * cp_industry_insight BESS 行业情报实体（AI 实质性分析，规范 A–I 模块）。
 * JSON 文本列（subcategories/key_details/key_metrics 等）由 Service 层
 * 序列化/反序列化，实体只透传字符串。
 */
@TableName("cp_industry_insight")
public class CpIndustryInsight {

    @TableId(value = "insight_id", type = IdType.INPUT)
    private String insightId;

    private String newsId;

    private String title;
    private String originalTitle;
    private String region;
    private String country;
    private String market;
    private String category;
    private String subcategories;
    private LocalDate eventDate;
    private LocalDate publicationDate;
    private String policyStatus;
    private String projectStatus;
    private String relevance;
    private String importance;
    private String noveltyLevel;
    private String applicationScenarios;
    private String summary;
    private String keyDetails;
    private String changes;
    private String keyMetrics;
    private String bessImplications;
    private String policyEvolution;
    private String openIssues;
    private String sources;
    private String atomicFacts;
    private String publishStatus;
    private String reviewReasons;
    private LocalDateTime analysisAsOf;
    private String aiModel;
    private String genStatus;
    private String errorSummary;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;

    public String getInsightId() { return insightId; }
    public void setInsightId(String insightId) { this.insightId = insightId; }
    public String getNewsId() { return newsId; }
    public void setNewsId(String newsId) { this.newsId = newsId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getOriginalTitle() { return originalTitle; }
    public void setOriginalTitle(String originalTitle) { this.originalTitle = originalTitle; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getMarket() { return market; }
    public void setMarket(String market) { this.market = market; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSubcategories() { return subcategories; }
    public void setSubcategories(String subcategories) { this.subcategories = subcategories; }
    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }
    public LocalDate getPublicationDate() { return publicationDate; }
    public void setPublicationDate(LocalDate publicationDate) { this.publicationDate = publicationDate; }
    public String getPolicyStatus() { return policyStatus; }
    public void setPolicyStatus(String policyStatus) { this.policyStatus = policyStatus; }
    public String getProjectStatus() { return projectStatus; }
    public void setProjectStatus(String projectStatus) { this.projectStatus = projectStatus; }
    public String getRelevance() { return relevance; }
    public void setRelevance(String relevance) { this.relevance = relevance; }
    public String getImportance() { return importance; }
    public void setImportance(String importance) { this.importance = importance; }
    public String getNoveltyLevel() { return noveltyLevel; }
    public void setNoveltyLevel(String noveltyLevel) { this.noveltyLevel = noveltyLevel; }
    public String getApplicationScenarios() { return applicationScenarios; }
    public void setApplicationScenarios(String applicationScenarios) { this.applicationScenarios = applicationScenarios; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getKeyDetails() { return keyDetails; }
    public void setKeyDetails(String keyDetails) { this.keyDetails = keyDetails; }
    public String getChanges() { return changes; }
    public void setChanges(String changes) { this.changes = changes; }
    public String getKeyMetrics() { return keyMetrics; }
    public void setKeyMetrics(String keyMetrics) { this.keyMetrics = keyMetrics; }
    public String getBessImplications() { return bessImplications; }
    public void setBessImplications(String bessImplications) { this.bessImplications = bessImplications; }
    public String getPolicyEvolution() { return policyEvolution; }
    public void setPolicyEvolution(String policyEvolution) { this.policyEvolution = policyEvolution; }
    public String getOpenIssues() { return openIssues; }
    public void setOpenIssues(String openIssues) { this.openIssues = openIssues; }
    public String getSources() { return sources; }
    public void setSources(String sources) { this.sources = sources; }
    public String getAtomicFacts() { return atomicFacts; }
    public void setAtomicFacts(String atomicFacts) { this.atomicFacts = atomicFacts; }
    public String getPublishStatus() { return publishStatus; }
    public void setPublishStatus(String publishStatus) { this.publishStatus = publishStatus; }
    public String getReviewReasons() { return reviewReasons; }
    public void setReviewReasons(String reviewReasons) { this.reviewReasons = reviewReasons; }
    public LocalDateTime getAnalysisAsOf() { return analysisAsOf; }
    public void setAnalysisAsOf(LocalDateTime analysisAsOf) { this.analysisAsOf = analysisAsOf; }
    public String getAiModel() { return aiModel; }
    public void setAiModel(String aiModel) { this.aiModel = aiModel; }
    public String getGenStatus() { return genStatus; }
    public void setGenStatus(String genStatus) { this.genStatus = genStatus; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
