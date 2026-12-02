package com.example.ums.processing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 分析中心·首页统计聚合（首页总览接口专用，聚合既有表 + V10 新表）。
 *
 * <p>所有查询以 Map 行返回（别名列），由 AnalysisHomeQueryService 组装为 DTO。
 * 真实口径：cp_competitor_event / cp_news+cp_news_analysis / cp_analysis_daily /
 * cp_industry_insight；演示口径：cp_indicator_point（lic-lc 增长序列）/
 * cp_forecast_accuracy / cp_project。
 */
@Mapper
public interface AnalysisHomeMapper {

    /** 重要竞对动态（近 30 天）：总数 + P1 重点数（真实统计；仅已发布，待人工确认不计数） */
    @Select("""
            SELECT COUNT(*) AS cnt, COALESCE(SUM(importance = 'P1'), 0) AS p1Cnt
            FROM cp_competitor_event
            WHERE event_date >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)
              AND review_status = 'PUBLISHED'
            """)
    Map<String, Object> selectCompetitorEvents30d();

    /** 重要政策更新（近 30 天）：cp_news 政策维度（cp_news_analysis.dimension）计数（真实统计） */
    @Select("""
            SELECT COUNT(*) AS cnt
            FROM cp_news n
            JOIN cp_news_analysis a ON a.news_id = n.article_id
            WHERE a.dimension = '政策与合规'
              AND n.publish_date >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)
            """)
    Map<String, Object> selectPolicyNews30d();

    /** 产业态势研判：最新成功生成的每日综述（含态势判断，维度优先级：市场 > 竞品 > 项目 > 政策） */
    @Select("""
            SELECT stat_date AS statDate, dimension AS dimension, summary AS summary,
                   judgment AS judgment, key_insights AS keyInsights, generated_at AS generatedAt
            FROM cp_analysis_daily
            WHERE status = 'SUCCESS' AND summary IS NOT NULL AND summary != ''
            ORDER BY stat_date DESC,
                     FIELD(dimension, '市场规模与趋势', '行业与竞品', '项目与机会', '政策与合规'),
                     generated_at DESC
            LIMIT 1
            """)
    Map<String, Object> selectLatestDailyBrief();

    /** 完整研判页：指定日期全维度综述行（维度固定顺序，含 judgment/actions/生成信息） */
    @Select("""
            SELECT stat_date AS statDate, dimension AS dimension, summary AS summary,
                   judgment AS judgment, key_insights AS keyInsights, focus_items AS focusItems,
                   actions AS actions, news_count AS newsCount, status AS status,
                   ai_model AS aiModel, error_summary AS errorSummary, generated_at AS generatedAt
            FROM cp_analysis_daily
            WHERE stat_date = #{statDate}
            ORDER BY FIELD(dimension, '市场规模与趋势', '行业与竞品', '项目与机会', '政策与合规'),
                     generated_at DESC
            """)
    List<Map<String, Object>> selectDailyBriefByDate(@Param("statDate") LocalDate statDate);

    /** 完整研判页：有成功综述的日期（倒序，供日期回溯切换） */
    @Select("""
            SELECT DISTINCT stat_date
            FROM cp_analysis_daily
            WHERE status = 'SUCCESS' AND summary IS NOT NULL AND summary != ''
            ORDER BY stat_date DESC
            LIMIT 60
            """)
    List<LocalDate> selectDailyBriefDates();

    /** 碳酸锂（lic-lc）历史实际价格点（周度） */
    @Select("""
            SELECT point_date AS pointDate, value AS value
            FROM cp_indicator_point
            WHERE series_code = 'lic-lc' AND subject = '' AND value_type = 'ACTUAL'
            ORDER BY point_date
            """)
    List<Map<String, Object>> selectLithiumHistory();

    /** 碳酸锂（lic-lc）机构预测点（月度 × 多机构） */
    @Select("""
            SELECT org AS org, point_date AS pointDate, value AS value
            FROM cp_indicator_point
            WHERE series_code = 'lic-lc' AND subject = '' AND value_type = 'FORECAST'
            ORDER BY org, point_date
            """)
    List<Map<String, Object>> selectLithiumForecasts();

    /** 机构预测表现（近 12 个月方向预测：观点/正错/准确率） */
    @Select("""
            SELECT org_name AS orgName, stance AS stance, correct_count AS correctCount,
                   wrong_count AS wrongCount, accuracy_pct AS accuracyPct,
                   eval_period AS evalPeriod, is_demo AS isDemo
            FROM cp_forecast_accuracy
            ORDER BY accuracy_pct DESC, org_name, id
            """)
    List<Map<String, Object>> selectForecastAccuracy();

    /** 分类情报最新 N 条（真实数据，READY 可发布；政策关键变化=政策与监管，供应链观点=竞争格局与供应链） */
    @Select("""
            SELECT insight_id AS insightId, title AS title, summary AS summary,
                   region AS region, event_date AS eventDate, importance AS importance
            FROM cp_industry_insight
            WHERE category = #{category}
              AND publish_status IN ('READY', 'READY_WITH_LIMITATIONS')
            ORDER BY event_date DESC, importance, id DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectInsightsByCategory(@Param("category") String category,
                                                       @Param("limit") int limit);

    /** 核心竞对异动：P1 动态最新 N 条（真实数据，含摘要） */
    @Select("""
            SELECT e.id AS id, c.name AS companyName, e.event_type AS eventType,
                   e.title AS title, e.summary AS summary, e.importance AS importance,
                   e.event_date AS eventDate, e.is_demo AS isDemo
            FROM cp_competitor_event e
            JOIN cp_competitor c ON e.competitor_id = c.id
            WHERE e.importance = 'P1'
            ORDER BY e.event_date DESC, e.id DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectCompetitorMoves(@Param("limit") int limit);

    /** 增长信号序列元数据（V10 三条演示序列） */
    @Select("""
            SELECT code AS code, name AS name
            FROM cp_indicator_series
            WHERE code IN ('growth-mena', 'growth-aidc', 'growth-cube')
            ORDER BY code
            """)
    List<Map<String, Object>> selectGrowthSeries();

    /** 增长信号趋势点（月度） */
    @Select("""
            SELECT series_code AS seriesCode, point_date AS pointDate, value AS value
            FROM cp_indicator_point
            WHERE series_code IN ('growth-mena', 'growth-aidc', 'growth-cube')
              AND subject = '' AND value_type = 'ACTUAL'
            ORDER BY series_code, point_date
            """)
    List<Map<String, Object>> selectGrowthPoints();

    /** 重点机会表：关注度倒序最新 N 条 */
    @Select("""
            SELECT project_name AS projectName, country AS country, scenario AS scenario,
                   capacity_mwh AS capacityMwh, stage AS stage, attention AS attention,
                   event_date AS eventDate, is_demo AS isDemo
            FROM cp_project
            ORDER BY attention DESC, event_date DESC, id DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> selectTopProjects(@Param("limit") int limit);

    /** 项目机会总数（KPI"项目机会数"） */
    @Select("SELECT COUNT(*) FROM cp_project")
    long countProjects();
}
