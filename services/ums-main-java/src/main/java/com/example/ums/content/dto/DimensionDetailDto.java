package com.example.ums.content.dto;

import java.util.List;
import java.util.Map;

/** 单维度统计看板（/api/v1/analysis/dimension/{dimension}）。 */
public record DimensionDetailDto(
        /** 维度标签（政策与合规/市场规模与趋势/行业与竞品/项目与机会） */
        String dimension,
        /** 该维度分析条数 */
        long total,
        /** 高影响力条数（评分 ≥ 70） */
        long highImpactCount,
        /** 覆盖区域数 */
        long regionCount,
        /** 平均重要性评分 */
        double avgScore,
        /** 区域 → 条数 */
        Map<String, Long> regionCounts,
        /** 近 12 月月度趋势 */
        List<TrendPointDto> monthly,
        /** 该维度 Top 高重要性资讯（默认 10 条） */
        List<TopNewsDto> topNews,
        /** 最新发布日 AI 综述（null=未生成/失败/当日无新闻，前端回退静态文案；查询路径不触发 LLM） */
        DailyBriefDto dailyBrief) {
}
