package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpCompetitorEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 竞对动态数据访问（BaseMapper 供 AI 抽取管道写入，沿用 mp 通用 CRUD）。
 *
 * <p>页面查询仍走 {@link CompetitorMapper#selectEvents()}（join 企业名、P1 优先）；
 * 本 Mapper 只服务抽取管道：
 * <ul>
 * <li>按 news_id 判幂等（同一新闻只抽取一次）</li>
 * <li>近 N 天已入库标题（跨源同事件标题相似度去重）</li>
 * <li>待人工确认列表（管理端审核）</li>
 * </ul>
 */
@Mapper
public interface CompetitorEventMapper extends BaseMapper<CpCompetitorEvent> {

    /** 指定新闻已抽取过的事件数（>0 视为已处理，幂等跳过） */
    @Select("SELECT COUNT(*) FROM cp_competitor_event WHERE news_id = #{newsId}")
    long countByNewsId(@Param("newsId") String newsId);

    /** 近 N 天已入库事件标题（含演示数据，跨源同事件相似度去重用） */
    @Select("""
            SELECT title FROM cp_competitor_event
            WHERE event_date >= #{since}
            """)
    List<String> selectTitlesSince(@Param("since") LocalDate since);

    /** 待人工确认列表（join 企业名与新闻标题，按时间倒序） */
    @Select("""
            SELECT e.id AS id, c.name AS companyName, e.event_category AS eventCategory,
                   e.segment AS segment, e.region AS region, e.confidence AS confidence,
                   e.title AS title, e.summary AS summary, e.importance AS importance,
                   e.event_date AS eventDate, e.news_id AS newsId, n.title AS newsTitle,
                   e.source_name AS sourceName, e.created_at AS createdAt
            FROM cp_competitor_event e
            JOIN cp_competitor c ON e.competitor_id = c.id
            LEFT JOIN cp_news n ON n.article_id = e.news_id
            WHERE e.review_status = 'PENDING'
            ORDER BY e.created_at DESC, e.id DESC
            """)
    List<java.util.Map<String, Object>> selectPendingReview();
}
