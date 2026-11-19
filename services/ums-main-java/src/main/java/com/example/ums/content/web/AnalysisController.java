package com.example.ums.content.web;

import com.example.ums.content.dto.AnalysisOverviewDto;
import com.example.ums.content.dto.DimensionDetailDto;
import com.example.ums.content.service.AnalysisQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;

/**
 * 分析中心统计 REST 接口（/api/v1/analysis/**，登录即可访问）。
 *
 * <p>数据源 cp_news_analysis（AI v2 region/dimension/importance_score 聚合），
 * 供前端分析中心首页与四个维度看板（政策与合规/市场规模与趋势/行业与竞品/项目与机会）。
 */
@RestController
@RequiredArgsConstructor
public class AnalysisController {

    private final AnalysisQueryService analysisQueryService;

    /**
     * 分析中心总览：总量 / 四维度计数 / 六区域计数 / 近 12 月趋势 / 全局 Top 资讯。
     * 示例：GET /api/v1/analysis/overview
     */
    @GetMapping("/api/v1/analysis/overview")
    public AnalysisOverviewDto overview() {
        return analysisQueryService.overview();
    }

    /**
     * 单维度看板统计：条数 / 高影响力数 / 区域分布 / 月度趋势 / Top 资讯。
     * 示例：GET /api/v1/analysis/dimension/政策与合规
     */
    @GetMapping("/api/v1/analysis/dimension/{dimension}")
    public DimensionDetailDto dimensionDetail(@PathVariable String dimension) {
        try {
            return analysisQueryService.dimensionDetail(dimension);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
