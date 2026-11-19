package com.example.ums.content.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 维度当日 AI 综述（DimensionDetailDto 内嵌，null 表示未生成/失败/无当日新闻，前端回退静态文案）。 */
public record DailyBriefDto(
        /** 统计日（= 生成时最新 publish_date） */
        LocalDate date,
        /** 维度导语（120-200 字中文） */
        String summary,
        /** 关键洞察（3-5 条） */
        List<String> keyInsights,
        /** 重点关注项（3-4 条，站内搜索关键词短语） */
        List<String> focusItems,
        /** 该维度当日资讯条数 */
        int newsCount,
        /** 最近一次成功生成时间 */
        LocalDateTime generatedAt,
        /** 生成模型（溯源） */
        String aiModel) {
}
