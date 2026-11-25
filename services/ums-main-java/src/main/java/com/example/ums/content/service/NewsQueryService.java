package com.example.ums.content.service;

import com.example.ums.content.dto.NewsDetailDto;
import com.example.ums.content.dto.NewsPageDto;
import com.example.ums.content.dto.SourceLatestDto;

import java.time.LocalDate;
import java.util.List;

/**
 * 内容查询服务（对外 REST 的业务层）。
 */
public interface NewsQueryService {

    /**
     * 时间线（publish_date DESC, article_id DESC；publish_date 为 NULL 的排末尾）。
     *
     * @param cursor    上一页返回的 nextCursor；null 表示第一页
     * @param limit     页大小（1~50，默认 20）
     * @param sourceId  信源筛选（可空）
     * @param category  主题标签筛选（可空，匹配 JSON 数组元素，如 "BESS"）
     * @param language  语言筛选（可空，BCP 47）
     * @param dateFrom  发布日期起（含，可空）
     * @param dateTo    发布日期止（含，可空）
     * @param region    AI 分析区域筛选（可空，cp_news_analysis.region，如 "欧洲"）
     * @param dimension AI 分析维度筛选（可空，cp_news_analysis.dimension 四维度）
     * @param q         关键词筛选（可空，LIKE 匹配标题 / AI 摘要）
     */
    NewsPageDto listTimeline(String cursor, int limit, String sourceId, String category,
                             String language, LocalDate dateFrom, LocalDate dateTo,
                             String region, String dimension, String q);

    /** 信源视图：每个信源最新一条资讯 + 入库总数（按 publish_date DESC 排序，无发布日期的信源排末尾） */
    List<SourceLatestDto> listSourceLatest();

    /** 详情（主表 + 正文 + 政策分析）；不存在返回 null */
    NewsDetailDto getDetail(String articleId);

    /**
     * 最新数据日（库内 MAX(publish_date)，60s 内存缓存）。
     * 前端"默认当天"筛选的口径来源：采集到的资讯发布时间通常为前一天，
     * 默认日期应落在最新有数据的一天，而非客户端时钟的今天。
     * 空表返回 null（由调用方自行回退）。
     */
    LocalDate latestDataDate();
}
