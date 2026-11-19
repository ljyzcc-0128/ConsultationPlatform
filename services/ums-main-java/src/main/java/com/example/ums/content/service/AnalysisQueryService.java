package com.example.ums.content.service;

import com.example.ums.content.dto.AnalysisOverviewDto;
import com.example.ums.content.dto.DimensionDetailDto;

/**
 * 分析中心统计服务（对外 REST 的业务层）：
 * 基于 cp_news_analysis（AI v2 region/dimension/importance_score）聚合，
 * 支撑分析中心首页与四个维度看板。
 */
public interface AnalysisQueryService {

    /** 总览：总量 / 四维度计数 / 六区域计数 / 近 12 月趋势 / 全局 Top 资讯 */
    AnalysisOverviewDto overview();

    /**
     * 单维度看板统计。
     *
     * @param dimension 维度标签，必须为政策与合规/市场规模与趋势/行业与竞品/项目与机会之一
     * @throws IllegalArgumentException 维度非法时抛出（Controller 转 400）
     */
    DimensionDetailDto dimensionDetail(String dimension);
}
