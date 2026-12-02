package com.example.ums.content.service;

import com.example.ums.content.dto.CompetitorOverviewDto;

/**
 * 竞品页聚合查询（GET /api/v1/analysis/competitor/overview）。
 *
 * <p>数据层四表：cp_competitor / cp_competitor_event / cp_shipment_stat / cp_product_spec，
 * 服务层一次聚合竞对卡、份额饼图、出货柱图、产品对标、竞对动态（供竞对卡动态要点）。
 */
public interface CompetitorQueryService {

    /**
     * 竞品页全量聚合数据（statYear 取最新有数据的年度）。
     *
     * @param region 区域口径（如欧洲/澳洲等）；为空或"全球"时取全球口径，
     *               有该区域统计行时份额/出货按区域返回，无数据时回退全球
     */
    CompetitorOverviewDto overview(String region);
}
