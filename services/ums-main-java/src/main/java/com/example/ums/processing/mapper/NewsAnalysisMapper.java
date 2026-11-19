package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpNewsAnalysis;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 分析中心统计聚合（cp_news_analysis × cp_news，AI v2 region/dimension/importance_score）。
 *
 * <p>所有查询以 Map 行返回（别名列），由 AnalysisQueryService 组装为 DTO；
 * dimension 参数为 null 时表示不过滤（全局口径）。
 */
@Mapper
public interface NewsAnalysisMapper extends BaseMapper<CpNewsAnalysis> {

    /** 全局总览聚合：分析总条数 / 平均分 / 高影响力数(≥70) / 最新资讯发布日 */
    @Select("""
            SELECT COUNT(*) AS total,
                   COALESCE(AVG(a.importance_score), 0) AS avgScore,
                   COALESCE(SUM(a.importance_score >= 70), 0) AS highImpact,
                   MAX(n.publish_date) AS latestDate
            FROM cp_news_analysis a
            LEFT JOIN cp_news n ON a.news_id = n.article_id
            """)
    Map<String, Object> selectOverviewAgg();

    /** 按维度计数（label=dimension, cnt=条数） */
    @Select("SELECT dimension AS label, COUNT(*) AS cnt FROM cp_news_analysis "
            + "WHERE dimension IS NOT NULL GROUP BY dimension")
    List<Map<String, Object>> selectDimensionCounts();

    /** 按区域计数（label=region, cnt=条数）；dimension 非空时限定单维度 */
    @Select("""
            <script>
            SELECT a.region AS label, COUNT(*) AS cnt
            FROM cp_news_analysis a
            WHERE a.region IS NOT NULL
            <if test="dimension != null">AND a.dimension = #{dimension}</if>
            GROUP BY a.region
            </script>
            """)
    List<Map<String, Object>> selectRegionCounts(@Param("dimension") String dimension);

    /** 月度趋势（month=YYYY-MM, dimension, cnt）；dimension 为 null 时返回全部维度 */
    @Select("""
            <script>
            SELECT DATE_FORMAT(n.publish_date, '%Y-%m') AS month, a.dimension AS dimension, COUNT(*) AS cnt
            FROM cp_news_analysis a
            JOIN cp_news n ON a.news_id = n.article_id
            WHERE n.publish_date IS NOT NULL
              AND n.publish_date &gt;= #{since}
            <if test="dimension != null">AND a.dimension = #{dimension}</if>
            GROUP BY month, a.dimension
            ORDER BY month
            </script>
            """)
    List<Map<String, Object>> selectMonthlyTrend(@Param("since") LocalDate since,
                                                 @Param("dimension") String dimension);

    /** 维度明细聚合：条数 / 高影响力数(≥70) / 覆盖区域数 / 平均分 */
    @Select("""
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(importance_score >= 70), 0) AS highImpact,
                   COUNT(DISTINCT region) AS regionCount,
                   COALESCE(AVG(importance_score), 0) AS avgScore
            FROM cp_news_analysis WHERE dimension = #{dimension}
            """)
    Map<String, Object> selectDimensionAgg(@Param("dimension") String dimension);

    /** 高重要性 Top 资讯（join cp_news 取标题/摘要/来源/日期）；dimension 为 null 时全局 */
    @Select("""
            <script>
            SELECT n.article_id AS articleId, n.title AS title, LEFT(n.summary, 120) AS summary,
                   n.source_name AS sourceName, n.publish_date AS publishDate, a.region AS region,
                   a.importance_score AS importanceScore
            FROM cp_news_analysis a
            JOIN cp_news n ON a.news_id = n.article_id
            WHERE 1 = 1
            <if test="dimension != null">AND a.dimension = #{dimension}</if>
            ORDER BY a.importance_score DESC, n.publish_date DESC, n.article_id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Map<String, Object>> selectTopNews(@Param("dimension") String dimension,
                                            @Param("limit") int limit);
}
