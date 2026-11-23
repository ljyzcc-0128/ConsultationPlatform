package com.example.ums.insight.service;

import com.example.ums.processing.model.CpInsightDimensionBrief;

import java.time.LocalDate;

/**
 * 分析中心四维度每日综述（v2.0 文档 5.2）。
 * 每日情报批次生成后调用 {@link #generateAll()}：按维度聚合最新事件级
 * Insight，LLM 生成一段综述叙事，dimension + 当日 唯一，重跑覆盖。
 */
public interface InsightDimensionBriefService {

    /** 四维度逐个生成（失败隔离），返回成功生成的维度数；briefDate=生成日期，事件按该日过滤 */
    int generateAll(LocalDate briefDate);

    /** 某维度综述（date 为空=最新一篇；无则 null） */
    CpInsightDimensionBrief latest(String dimension, LocalDate date);
}
