package com.example.ums.content.service;

import com.example.ums.content.dto.CompetitorDetailDto;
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
     * @param range  时间窗口（1d/7d/30d/90d，缺省 30d）：仅事件类模块
     *               （份额容量聚合 / 竞对卡跟踪数 / 最新动态）按窗口过滤；
     *               产品与技术对标为静态规格，不随窗口变化
     */
    CompetitorOverviewDto overview(String region, String range);

    /**
     * 企业详情（「查看详情」抽屉）：档案 + 区域位次 + 全部已发布动态时间线 +
     * 月度容量聚合 + 产品规格 + AI 企业研判（competitor_company_{id}，未生成为 null）。
     *
     * @param id cp_competitor.id
     * @return 详情聚合；企业不存在返回 null（前端提示）
     */
    CompetitorDetailDto detail(long id);
}
