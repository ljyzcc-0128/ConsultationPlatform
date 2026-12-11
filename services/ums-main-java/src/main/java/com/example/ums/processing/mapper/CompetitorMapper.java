package com.example.ums.processing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 竞品页统计聚合（cp_competitor / cp_competitor_event / cp_shipment_stat / cp_product_spec）。
 *
 * <p>所有查询以 Map 行返回（别名列），由 CompetitorQueryService 组装为 DTO；
 * 查询同时命中真实数据与演示数据（is_demo），前端统一标注演示来源。
 */
@Mapper
public interface CompetitorMapper {

    /** 关注企业列表（is_key 重点对标在前，名称升序） */
    @Select("""
            SELECT id AS id, name AS name, logo_url AS logoUrl, is_key AS isKey,
                   segments AS segments, status AS status, is_demo AS isDemo
            FROM cp_competitor
            WHERE status = 'ACTIVE'
            ORDER BY is_key DESC, name
            """)
    List<Map<String, Object>> selectCompetitors();

    /** 竞对动态聚合（按企业计数：跟踪条数 + P1 重点动态数；仅统计时间窗口内事件） */
    @Select("""
            SELECT competitor_id AS competitorId,
                   COUNT(*) AS cnt,
                   COALESCE(SUM(importance = 'P1'), 0) AS keyCnt
            FROM cp_competitor_event
            WHERE event_date >= #{dateFrom}
            GROUP BY competitor_id
            """)
    List<Map<String, Object>> selectEventAgg(@Param("dateFrom") LocalDate dateFrom);

    /** 竞对动态明细（join 企业名称，P1 优先、按事件日期倒序；仅窗口内已发布，待人工确认不展示） */
    @Select("""
            SELECT e.id AS id, e.competitor_id AS competitorId, c.name AS companyName,
                   e.event_type AS eventType, e.event_category AS eventCategory,
                   e.segment AS segment, e.region AS region,
                   e.title AS title, e.summary AS summary,
                   e.importance AS importance, e.event_date AS eventDate, e.is_demo AS isDemo,
                   e.news_id AS newsId
            FROM cp_competitor_event e
            JOIN cp_competitor c ON e.competitor_id = c.id
            WHERE e.review_status = 'PUBLISHED' AND e.event_date >= #{dateFrom}
            ORDER BY FIELD(e.importance, 'P1', 'P2', 'P3'), e.event_date DESC, e.id DESC
            """)
    List<Map<String, Object>> selectEvents(@Param("dateFrom") LocalDate dateFrom);

    /** 抽取管道用：跟踪中企业名单（id/名称/别名，供 LLM prompt 上下文与公司名消歧） */
    @Select("""
            SELECT id AS id, name AS name, aliases AS aliases
            FROM cp_competitor
            WHERE status = 'ACTIVE'
            ORDER BY is_key DESC, name
            """)
    List<Map<String, Object>> selectActiveCompetitors();

    /** 抽取管道用：回写从正文自动学习到的企业别名（JSON 数组字符串） */
    @Update("UPDATE cp_competitor SET aliases = #{aliases} WHERE id = #{id}")
    int updateAliases(@Param("id") Long id, @Param("aliases") String aliases);

    /** 最新有数据的统计年度（无数据返回 null） */
    @Select("SELECT MAX(stat_year) FROM cp_shipment_stat")
    Integer selectLatestYear();

    /** 出货/份额统计（指定年度与细分；含"全球合计/其他"汇总行；region 为空=全球口径） */
    @Select("""
            SELECT company_name AS companyName, shipment_gwh AS shipmentGwh,
                   market_share_pct AS marketSharePct, yoy_pct AS yoyPct,
                   region AS region, is_demo AS isDemo
            FROM cp_shipment_stat
            WHERE stat_year = #{year} AND segment = #{segment}
            ORDER BY market_share_pct DESC
            """)
    List<Map<String, Object>> selectShipmentStats(@Param("year") int year,
                                                  @Param("segment") String segment);

    /**
     * 竞品页「竞争格局概览」：按企业 × 细分 × 区域汇总窗口 [dateFrom, dateTo) 内真实事件容量
     * （信源抽取，is_demo=0）。dateTo 为 null 表示截至当前（当期窗口）；同比窗口传入
     * 「去年同期」区间（dateFrom-1 年 ~ 当前-1 年）即可在同一方法内取历史口径。
     */
    @Select("""
            SELECT c.name AS companyName, e.segment AS segment, e.region AS region,
                   SUM(e.capacity_mwh) AS mwh, COUNT(*) AS cnt
            FROM cp_competitor_event e
            JOIN cp_competitor c ON e.competitor_id = c.id
            WHERE e.review_status = 'PUBLISHED' AND e.is_demo = 0
              AND e.capacity_mwh IS NOT NULL AND e.capacity_mwh > 0
              AND e.event_category IN ('签约','订单','中标','出货')
              AND e.segment IS NOT NULL
              AND e.event_date >= #{dateFrom}
              AND (#{dateTo} IS NULL OR e.event_date < #{dateTo})
            GROUP BY c.id, c.name, e.segment, e.region
            ORDER BY mwh DESC
            """)
    List<Map<String, Object>> selectEventCapacityWindow(@Param("dateFrom") LocalDate dateFrom,
                                                        @Param("dateTo") LocalDate dateTo);

    /** 产品对标明细（join 企业名称，按细分与容量倒序；product_type 为产品形态分类） */
    @Select("""
            SELECT c.name AS companyName, p.product_name AS productName, p.product_type AS productType,
                   p.segment AS segment,
                   p.capacity_value AS capacityValue, p.capacity_unit AS capacityUnit,
                   p.efficiency_pct AS efficiencyPct,
                   p.price_per_wh AS pricePerWh, p.price_note AS priceNote,
                   p.tech_route AS techRoute,
                   p.safety_plan AS safetyPlan, p.core_selling_point AS sellingPoint,
                   p.pain_point AS painPoint, p.is_demo AS isDemo,
                   p.overall_solution AS overallSolution, p.value_positioning AS valuePositioning
            FROM cp_product_spec p
            JOIN cp_competitor c ON p.competitor_id = c.id
            ORDER BY p.segment, p.capacity_value DESC
            """)
    List<Map<String, Object>> selectProductSpecs();
}
