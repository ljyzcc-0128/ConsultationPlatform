package com.example.ums.content.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 分析中心总览（/api/v1/analysis/overview）：四维度 × 六区域聚合 + 近 12 月趋势 + 全局 Top 资讯。
 *
 * <p>数据源 cp_news_analysis（AI v2 加工后填充），统计口径与资讯中心维度标签一致。
 */
public record AnalysisOverviewDto(
        /** AI 分析资讯总条数 */
        long total,
        /** 平均重要性评分（0-100） */
        double avgScore,
        /** 高影响力条数（评分 ≥ 70） */
        long highImpactCount,
        /** 最新资讯发布日（库内） */
        LocalDate latestPublishDate,
        /** 维度 → 条数（政策与合规/市场规模与趋势/行业与竞品/项目与机会） */
        Map<String, Long> dimensionCounts,
        /** 区域 → 条数（中东/拉美/北美/欧洲/中国/亚太） */
        Map<String, Long> regionCounts,
        /** 近 12 月月度趋势（month + dimension + count） */
        List<TrendPointDto> monthly,
        /** 全局高重要性 Top 资讯（默认 5 条） */
        List<TopNewsDto> topNews) {
}
