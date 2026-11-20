package com.example.ums.processing.model;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 分析中心四维度每日综述（v2.0 文档 5.2）。
 * 每日情报批次后按维度聚合事件级 Insight，LLM 生成综述叙事。
 */
@Data
public class CpInsightDimensionBrief {

    private Long id;

    /** 维度键：policy/market/industry/project */
    private String dimension;

    /** 综述日期（生成日） */
    private LocalDate briefDate;

    /** 综述正文 */
    private String content;

    /** 该维度可发布情报总数 */
    private Integer eventCount;

    private Integer p1Count;

    private Integer p2Count;

    private Integer p3Count;

    /** 参与综述的 insight_id JSON 数组 */
    private String sourceInsights;

    private String aiModel;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
