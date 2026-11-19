package com.example.ums.ai.dto;

import java.util.List;

/**
 * AI 分析结果 v2（cp_news_analysis 回填数据源，资讯中心形态）。
 * JSON 解析容错：字段缺失即为 null，由调用方按可空处理。
 *
 * @param region          区域（中东/拉美/北美/欧洲/中国/亚太，单选）
 * @param dimension       分析维度（政策与合规/市场规模与趋势/行业与竞品/项目与机会，单选）
 * @param coreViews       核心观点要点（2-4 条）
 * @param impact          影响判断
 * @param opportunity     潜在机会
 * @param importanceScore AI 重要性评分 0-100
 */
public record AnalysisResult(
        String region,
        String dimension,
        List<String> coreViews,
        String impact,
        String opportunity,
        Integer importanceScore) {
}
