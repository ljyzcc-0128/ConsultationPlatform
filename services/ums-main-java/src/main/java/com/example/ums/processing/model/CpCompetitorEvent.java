package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * cp_competitor_event 竞对动态实体（MyBatis-Plus 映射）。
 *
 * <p>两条写入路径：
 * <ul>
 * <li>V9 演示种子（is_demo=1）：手工维护，news_id 为空</li>
 * <li>AI 自动抽取管道（is_demo=0）：news_id 关联 cp_news 溯源，
 *     segment/confidence/review_status 为抽取管道专属字段</li>
 * </ul>
 * created_at 由数据库 DEFAULT CURRENT_TIMESTAMP 维护，不映射。
 */
@TableName("cp_competitor_event")
public class CpCompetitorEvent {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long competitorId;

    /** 页面五类：新品发布/技术突破/市场拓展/产能布局/经营动态（前端筛选契约） */
    private String eventType;

    /** AI 抽取六类原类目：签约/订单/出货/新品/扩产/中标（演示数据为 null） */
    private String eventCategory;

    /** 细分市场：大储/工商储/户储（AI 容量阈值归类，演示数据为 null） */
    private String segment;

    /** 应用场景：独立储能/光伏配储/风电配储/微电网/备电/AIDC/其他（AI 抽取，未识别为 null） */
    private String scenario;

    /** 事件所在区域（AI 抽取） */
    private String region;

    /** 事件涉及容量（MWh；签约/订单/中标/出货类新闻抽取，供竞争格局概览聚合） */
    private BigDecimal capacityMwh;

    /** LLM 抽取置信度 0-1（AI 抽取） */
    private BigDecimal confidence;

    /** 审核状态：PUBLISHED / PENDING（低置信待人工确认） */
    private String reviewStatus;

    private String title;
    private String summary;

    /** 重要度 P1/P2/P3 */
    private String importance;

    private LocalDate eventDate;

    /** 关联 cp_news.article_id（溯源，AI 抽取必填） */
    private String newsId;

    /** 演示数据标记 1=是 */
    private Integer isDemo;

    private String sourceName;

    /** DB 自动维护，仅查询映射用 */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getCompetitorId() { return competitorId; }
    public void setCompetitorId(Long competitorId) { this.competitorId = competitorId; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getEventCategory() { return eventCategory; }
    public void setEventCategory(String eventCategory) { this.eventCategory = eventCategory; }
    public String getSegment() { return segment; }
    public void setSegment(String segment) { this.segment = segment; }
    public String getScenario() { return scenario; }
    public void setScenario(String scenario) { this.scenario = scenario; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public BigDecimal getCapacityMwh() { return capacityMwh; }
    public void setCapacityMwh(BigDecimal capacityMwh) { this.capacityMwh = capacityMwh; }
    public BigDecimal getConfidence() { return confidence; }
    public void setConfidence(BigDecimal confidence) { this.confidence = confidence; }
    public String getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(String reviewStatus) { this.reviewStatus = reviewStatus; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getImportance() { return importance; }
    public void setImportance(String importance) { this.importance = importance; }
    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }
    public String getNewsId() { return newsId; }
    public void setNewsId(String newsId) { this.newsId = newsId; }
    public Integer getIsDemo() { return isDemo; }
    public void setIsDemo(Integer isDemo) { this.isDemo = isDemo; }
    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
