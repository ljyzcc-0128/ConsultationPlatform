package com.example.ums.content.web;

import com.example.ums.content.dto.DailyBriefData;
import com.example.ums.content.dto.HomeOverviewDto;
import com.example.ums.content.service.AnalysisHomeQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

/**
 * 分析中心·首页（全球储能产业态势总览）REST 接口（/api/v1/analysis/**，登录即可访问）。
 *
 * <p>服务端一次聚合：KPI 行（全部为每日信源爬取的真实统计：竞对/政策计数、
 * cp_market_metric 市场规模、项目数、锂价）、
 * AI 产业态势研判、碳酸锂价格与机构预测、机构预测表现、政策关键变化、
 * 核心竞对异动、增长信号、重点项目机会。
 */
@RestController
@RequiredArgsConstructor
public class AnalysisHomeController {

    private final AnalysisHomeQueryService analysisHomeQueryService;

    /**
     * 首页总览聚合数据。
     * 示例：GET /api/v1/analysis/home/overview
     */
    @GetMapping("/api/v1/analysis/home/overview")
    public HomeOverviewDto overview() {
        return analysisHomeQueryService.overview();
    }

    /**
     * 完整研判页：某日全维度 AI 综述（cp_analysis_daily）+ 可回溯日期。
     * date 缺省=最新有数据的日期；FAILED 行原样返回由前端展示失败原因。
     * 示例：GET /api/v1/analysis/daily-brief?date=2026-11-25
     */
    @GetMapping("/api/v1/analysis/daily-brief")
    public DailyBriefData dailyBrief(@RequestParam(required = false) String date) {
        return analysisHomeQueryService.dailyBrief(
                date == null || date.isBlank() ? null : java.time.LocalDate.parse(date));
    }
}
