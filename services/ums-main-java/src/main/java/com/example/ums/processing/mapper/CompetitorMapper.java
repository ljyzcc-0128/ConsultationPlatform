package com.example.ums.processing.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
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
 * 口径为每日信源爬取的真实数据（事件抽取产物 is_demo=0）。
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

    // ---------------- 企业详情（查看详情抽屉） ----------------

    /** 企业完整主档（含别名/备注；不存在返回 null） */
    @Select("""
            SELECT id AS id, name AS name, logo_url AS logoUrl, is_key AS isKey,
                   segments AS segments, status AS status, aliases AS aliases,
                   note AS note, source_name AS sourceName, is_demo AS isDemo
            FROM cp_competitor
            WHERE id = #{id}
            """)
    Map<String, Object> selectCompetitorById(@Param("id") long id);

    /** 企业全部已发布动态（详情页时间线：全量不分窗口，日期倒序） */
    @Select("""
            SELECT id AS id, event_type AS eventType, event_category AS eventCategory,
                   segment AS segment, region AS region, scenario AS scenario,
                   title AS title, summary AS summary, importance AS importance,
                   event_date AS eventDate, capacity_mwh AS capacityMwh,
                   confidence AS confidence, news_id AS newsId,
                   source_name AS sourceName, is_demo AS isDemo
            FROM cp_competitor_event
            WHERE competitor_id = #{competitorId} AND review_status = 'PUBLISHED'
            ORDER BY event_date DESC, id DESC
            """)
    List<Map<String, Object>> selectEventsByCompany(@Param("competitorId") long competitorId);

    /** 企业月度容量聚合（详情页柱图：签约/订单/中标/出货类已发布真实事件） */
    @Select("""
            SELECT DATE_FORMAT(event_date, '%Y-%m') AS month, SUM(capacity_mwh) AS mwh
            FROM cp_competitor_event
            WHERE competitor_id = #{competitorId} AND review_status = 'PUBLISHED' AND is_demo = 0
              AND capacity_mwh IS NOT NULL AND capacity_mwh > 0
              AND event_category IN ('签约', '订单', '中标', '出货')
              AND event_date IS NOT NULL
            GROUP BY month
            ORDER BY month
            """)
    List<Map<String, Object>> selectMonthlyCapacity(@Param("competitorId") long competitorId);

    /** 企业产品规格（详情页产品表，按细分与容量倒序） */
    @Select("""
            SELECT product_name AS productName, product_type AS productType, segment AS segment,
                   capacity_value AS capacityValue, capacity_unit AS capacityUnit,
                   efficiency_pct AS efficiencyPct, price_per_wh AS pricePerWh, price_note AS priceNote,
                   tech_route AS techRoute, safety_plan AS safetyPlan,
                   core_selling_point AS sellingPoint, pain_point AS painPoint,
                   overall_solution AS overallSolution, value_positioning AS valuePositioning,
                   source_name AS sourceName, is_demo AS isDemo
            FROM cp_product_spec
            WHERE competitor_id = #{competitorId}
            ORDER BY segment, capacity_value DESC
            """)
    List<Map<String, Object>> selectProductsByCompany(@Param("competitorId") long competitorId);

    /** 区域竞品位次底档全量（服务层按企业名+别名匹配；表仅百余行，一次取完免动态 SQL） */
    @Select("""
            SELECT segment AS segment, region AS region, brand_name AS brandName,
                   rank_no AS rankNo, is_key AS isKey
            FROM cp_competitor_region_brand
            ORDER BY segment, region, rank_no
            """)
    List<Map<String, Object>> selectRegionBrandRanks();

    // ---------------- AI 企业研判卡（competitor_company_{id}） ----------------

    /** 近窗口内有已发布动态的企业 id（按动态条数降序，限条数控制单批 token 成本） */
    @Select("""
            SELECT competitor_id AS competitorId
            FROM cp_competitor_event
            WHERE review_status = 'PUBLISHED' AND event_date >= #{dateFrom}
            GROUP BY competitor_id
            ORDER BY COUNT(*) DESC
            LIMIT #{limit}
            """)
    List<Long> selectCompetitorIdsWithEventsSince(@Param("dateFrom") LocalDate dateFrom,
                                                  @Param("limit") int limit);

    // ---------------- 管理关注企业（后台维护） ----------------

    /** 管理抽屉：全部关注企业主档（含 PAUSED、别名、备注） */
    @Select("""
            SELECT id AS id, name AS name, logo_url AS logoUrl, is_key AS isKey,
                   segments AS segments, status AS status, aliases AS aliases,
                   note AS note, source_name AS sourceName, is_demo AS isDemo
            FROM cp_competitor
            ORDER BY is_key DESC, status, name
            """)
    List<Map<String, Object>> selectCompetitorsAdmin();

    /** 管理抽屉：各企业历史动态总数（全量口径，非时间窗口） */
    @Select("""
            SELECT competitor_id AS competitorId, COUNT(*) AS cnt
            FROM cp_competitor_event
            GROUP BY competitor_id
            """)
    List<Map<String, Object>> selectEventCountAll();

    /** 按名称查企业（批量导入幂等判据；不存在返回 null） */
    @Select("SELECT id AS id, aliases AS aliases, segments AS segments FROM cp_competitor WHERE name = #{name}")
    Map<String, Object> selectCompetitorByName(@Param("name") String name);

    /** 新增关注企业（服务层先查后插保证幂等，uk_name 唯一键兜底） */
    @Insert("""
            INSERT INTO cp_competitor (name, logo_url, is_key, segments, status, is_demo, source_name, note)
            VALUES (#{name}, #{logoUrl}, #{isKey}, #{segments}, #{status}, 0, #{sourceName}, #{note})
            """)
    int insertCompetitor(@Param("name") String name, @Param("logoUrl") String logoUrl,
                         @Param("isKey") boolean isKey, @Param("segments") String segments,
                         @Param("status") String status, @Param("sourceName") String sourceName,
                         @Param("note") String note);

    /** 编辑关注企业主档（名称/Logo/重点对标/细分/状态/别名/备注） */
    @Update("""
            UPDATE cp_competitor
            SET name = #{name}, logo_url = #{logoUrl}, is_key = #{isKey},
                segments = #{segments}, status = #{status}, aliases = #{aliases}, note = #{note}
            WHERE id = #{id}
            """)
    int updateCompetitor(@Param("id") long id, @Param("name") String name,
                         @Param("logoUrl") String logoUrl, @Param("isKey") boolean isKey,
                         @Param("segments") String segments, @Param("status") String status,
                         @Param("aliases") String aliases, @Param("note") String note);

    /** 批量导入：已存在企业合并细分覆盖（segments JSON 字符串） */
    @Update("UPDATE cp_competitor SET segments = #{segments} WHERE id = #{id}")
    int updateSegments(@Param("id") long id, @Param("segments") String segments);

    /** 企业历史动态总数（删除前置校验：有动态的企业不可删除，避免事件悬空） */
    @Select("SELECT COUNT(*) FROM cp_competitor_event WHERE competitor_id = #{id}")
    long countEventsByCompetitor(@Param("id") long id);

    /** 删除关注企业（仅无动态数据的企业；有名企历史动态时服务层拒绝） */
    @Delete("DELETE FROM cp_competitor WHERE id = #{id}")
    int deleteCompetitor(@Param("id") long id);
}
