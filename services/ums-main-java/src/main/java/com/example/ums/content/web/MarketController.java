package com.example.ums.content.web;

import com.example.ums.content.dto.MarketOverviewDto;
import com.example.ums.content.service.MarketQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

/**
 * 市场规模与趋势页（分析中心 /analysis/market）REST 接口（/api/v1/analysis/**，登录即可访问）。
 *
 * <p>数据源 cp_competitor_event（信源事件容量聚合，is_demo=0）/ cp_product_spec /
 * cp_analysis_daily / cp_industry_insight，服务端一次聚合 KPI、区域排行、事件类型结构、
 * 市场结构矩阵、产品容量段、月度趋势、洞察与市场观察。
 */
@RestController
@RequiredArgsConstructor
public class MarketController {

    private final MarketQueryService marketQueryService;

    /**
     * 市场规模与趋势聚合数据。
     * 示例：GET /api/v1/analysis/market/overview?region=沙特阿拉伯&segment=大储&range=90d
     *
     * @param region  区域筛选（可选，归一后区域名；缺省=全部）
     * @param segment 细分筛选（可选，大储/工商储/户储；缺省=全部）
     * @param range   时间窗口（可选，30d/90d/365d/all；缺省=90d）
     */
    @GetMapping("/api/v1/analysis/market/overview")
    public MarketOverviewDto overview(
            @RequestParam(name = "region", required = false) String region,
            @RequestParam(name = "segment", required = false) String segment,
            @RequestParam(name = "range", required = false) String range) {
        return marketQueryService.overview(region, segment, range);
    }
}
