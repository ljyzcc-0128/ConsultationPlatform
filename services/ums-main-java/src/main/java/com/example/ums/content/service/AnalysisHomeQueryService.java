package com.example.ums.content.service;

import com.example.ums.content.dto.DailyBriefData;
import com.example.ums.content.dto.HomeOverviewDto;

/**
 * 分析中心·首页聚合查询（GET /api/v1/analysis/home/overview）。
 *
 * <p>数据层：cp_competitor_event / cp_news+cp_news_analysis / cp_analysis_daily /
 * cp_industry_insight / cp_indicator_point / cp_forecast_accuracy / cp_project /
 * cp_market_metric（全部真实口径），服务层一次聚合 KPI、AI 研判、锂价、预测表现、
 * 政策变化、竞对异动、增长信号、重点机会；无数据区块返回空。
 */
public interface AnalysisHomeQueryService {

    /** 首页全量聚合数据 */
    HomeOverviewDto overview();

    /** 完整研判页：某日全维度 AI 综述 + 可用日期（date 缺省=最新有数据的日期） */
    DailyBriefData dailyBrief(java.time.LocalDate date);
}
