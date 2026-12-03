package com.example.ums.content.service;

import com.example.ums.content.dto.MarketOverviewDto;

/**
 * 市场规模与趋势维度聚合服务（分析中心 /analysis/market）。
 */
public interface MarketQueryService {

    /**
     * 市场规模与趋势页聚合数据。
     *
     * @param region  区域筛选（可选，归一后区域名；缺省=全部区域）
     * @param segment 细分筛选（可选，大储/工商储/户储；缺省=全部细分）
     * @param range   时间窗口（可选，30d/90d/365d/all；缺省=90d）
     */
    MarketOverviewDto overview(String region, String segment, String range);
}
