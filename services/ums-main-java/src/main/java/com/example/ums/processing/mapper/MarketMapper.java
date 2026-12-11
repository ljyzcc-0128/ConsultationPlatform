package com.example.ums.processing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 分析中心·市场规模与趋势聚合查询（cp_competitor_event / cp_product_spec /
 * cp_analysis_daily / cp_industry_insight）。
 *
 * <p>所有查询以 Map 行返回（别名列），由 MarketQueryService 组装为 DTO。
 * 事件类查询仅取真实数据（is_demo=0 且 review_status=PUBLISHED）；
 * 时间窗口为空时不加日期过滤（全部口径）。
 */
@Mapper
public interface MarketMapper {

    /**
     * 窗口内真实事件明细（供 KPI/区域/结构/趋势聚合）。
     * 区域归一、容量口径等由服务层处理，SQL 只做数据过滤。
     */
    @Select("""
            SELECT e.event_category AS category, e.segment AS segment, e.region AS region,
                   e.capacity_mwh AS mwh, e.event_date AS eventDate, e.importance AS importance
            FROM cp_competitor_event e
            WHERE e.review_status = 'PUBLISHED' AND e.is_demo = 0
              AND (#{dateFrom} IS NULL OR e.event_date >= #{dateFrom})
            ORDER BY e.event_date DESC, e.id DESC
            """)
    List<Map<String, Object>> selectEvents(@Param("dateFrom") LocalDate dateFrom);

    /** 产品容量段明细（join 企业名称，按细分与容量倒序；静态规格，不随时间变化） */
    @Select("""
            SELECT c.name AS companyName, p.product_name AS productName, p.product_type AS productType,
                   p.segment AS segment, p.capacity_value AS capacityValue, p.capacity_unit AS capacityUnit
            FROM cp_product_spec p
            JOIN cp_competitor c ON p.competitor_id = c.id
            ORDER BY p.segment, p.capacity_value DESC
            """)
    List<Map<String, Object>> selectProducts();

    /** 市场规模维度最新每日分析（无则返回 null） */
    @Select("""
            SELECT d.stat_date AS statDate, d.dimension AS dimension, d.summary AS summary,
                   d.key_insights AS keyInsights, d.judgment AS judgment, d.news_count AS newsCount
            FROM cp_analysis_daily d
            WHERE d.dimension = '市场规模与趋势' AND d.status = 'SUCCESS'
            ORDER BY d.stat_date DESC
            LIMIT 1
            """)
    Map<String, Object> selectLatestDailyBrief();

    /**
     * 全球新增装机年度序列（cp_market_metric 真实值 + 预测基线，卡6 装机趋势）。
     * metric_code：installed_gwh 历史装机 / forecast_gwh 预测装机；region='global'、segment='' 为全球全市场口径。
     */
    @Select("""
            SELECT m.period AS period, m.value AS value, m.unit AS unit,
                   m.metric_code AS metricCode, m.is_forecast AS isForecast
            FROM cp_market_metric m
            WHERE m.metric_code IN ('installed_gwh', 'forecast_gwh')
              AND m.region = 'global' AND m.segment = ''
              AND m.is_demo = 0
            ORDER BY m.period
            """)
    List<Map<String, Object>> selectGlobalInstalledSeries();

    /** 市场规模类事件级洞察（P1 优先、事件日期倒序，取前 N 条） */
    @Select("""
            SELECT i.title AS title, i.category AS category, i.region AS region,
                   i.importance AS importance, i.event_date AS eventDate, i.summary AS summary
            FROM cp_industry_insight i
            WHERE i.category IN ('市场规模与趋势', '市场规模与需求')
            ORDER BY FIELD(i.importance, 'P1', 'P2', 'P3'), i.event_date DESC, i.id DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectMarketInsights(@Param("limit") int limit);
}
