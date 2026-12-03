package com.example.ums.content.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 资讯详情：列表项全部字段 + 正文 + 政策与影响分析（AI 加工后填充，可为空）。
 */
public record NewsDetailDto(
        String articleId,
        String sourceId,
        String sourceName,
        String title,
        String originalUrl,
        LocalDate publishDate,
        java.time.LocalDateTime publishTime,
        String author,
        String language,
        List<String> category,
        String summary,
        String duplicateGroupId,
        String body,
        AnalysisDto analysis) {

    /** cp_news_analysis 1:1（AI 分析 v2：区域×维度，AI 加工后填充） */
    public record AnalysisDto(
            /** 区域：中东/拉美/北美/欧洲/中国/亚太 */
            String region,
            /** 分析维度：政策与合规/市场规模与趋势/行业与竞品/项目与机会 */
            String dimension,
            /** 核心观点（2-4 条） */
            List<String> coreViews,
            /** 影响判断 */
            String impact,
            /** 潜在机会 */
            String opportunity,
            /** AI 重要性评分 0-100 */
            Integer importanceScore,
            /** 政策要点（AI v3）：一句话概括政策/事件的核心要点 */
            String policyPoints,
            /** 行业影响（AI v3）：对行业格局的影响 */
            String industryImpact,
            /** 企业建议（AI v3）：企业可采取的行动建议 */
            String companySuggestions) {
    }
}
