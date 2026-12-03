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
 * @param policyPoints    政策要点（AI v3）：一句话概括政策/事件的核心要点，未涉及为 null
 * @param industryImpact  行业影响（AI v3）：对行业格局的影响，未涉及为 null
 * @param companySuggestions 企业建议（AI v3）：企业可采取的行动建议，未涉及为 null
 */
public record AnalysisResult(
        String region,
        String dimension,
        List<String> coreViews,
        String impact,
        String opportunity,
        Integer importanceScore,
        String policyPoints,
        String industryImpact,
        String companySuggestions) {
}
