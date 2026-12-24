package com.example.ums.content.web;

import com.example.ums.content.dto.CompetitorDetailDto;
import com.example.ums.content.dto.CompetitorOverviewDto;
import com.example.ums.content.service.CompetitorQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

/**
 * 竞品页（分析中心·行业与竞品维度）REST 接口（/api/v1/analysis/**，登录即可访问）。
 *
 * <p>数据源 cp_competitor / cp_competitor_event / cp_shipment_stat / cp_product_spec，
 * 服务端一次聚合竞对卡、份额饼图、出货柱图、产品对标、竞对动态。
 */
@RestController
@RequiredArgsConstructor
public class CompetitorController {

    private final CompetitorQueryService competitorQueryService;

    /**
     * 竞品页聚合数据：竞对卡 / 份额饼图 / 出货柱图 / 产品对标表 / 竞对动态。
     * 示例：GET /api/v1/analysis/competitor/overview?region=欧洲&range=7d
     *
     * @param region 区域口径（可选，如欧洲/澳洲；缺省=全球口径）
     * @param range  时间窗口（可选，1d/7d/30d/90d；缺省=30d）：仅约束事件类模块
     *               （份额容量聚合 / 竞对卡跟踪数 / 最新动态），产品对标为静态口径
     */
    @GetMapping("/api/v1/analysis/competitor/overview")
    public CompetitorOverviewDto overview(
            @RequestParam(name = "region", required = false) String region,
            @RequestParam(name = "range", required = false) String range) {
        return competitorQueryService.overview(region, range);
    }

    /**
     * 企业详情（「查看详情」抽屉）：企业档案 + 区域竞品位次 + 全部已发布动态时间线
     * （带溯源 newsId/来源/容量/置信度）+ 月度容量聚合 + 产品规格 + AI 企业研判。
     * 示例：GET /api/v1/analysis/competitor/3/detail
     */
    @GetMapping("/api/v1/analysis/competitor/{id}/detail")
    public CompetitorDetailDto detail(@PathVariable long id) {
        return competitorQueryService.detail(id);
    }
}
