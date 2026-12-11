package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpMarketMetric;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 市场指标时序 Mapper（cp_market_metric，分析中心装机/价格/预测真实基线）。
 *
 * <p>继承 BaseMapper 以支持 AI 抽取管道所需的按 news_id 幂等查询与 force 重抽删除；
 * 页面读取由后续排期#15 接入（本步只落抽取通道）。
 */
@Mapper
public interface MarketMetricMapper extends BaseMapper<CpMarketMetric> {

    /**
     * 幂等 upsert：同 (信源, 指标, 区域, 细分, 期间, 是否预测) 重复采集时覆盖值与溯源。
     * 唯一键 uk_metric_identity 见 V33__market_metric.sql。
     * news_id 以 COALESCE 保留：爬虫直推传 null 时不清空已由抽取通道写入的溯源值。
     */
    @Insert("""
            INSERT INTO cp_market_metric
                (region, segment, metric_code, period, value, unit, direction,
                 is_forecast, source_code, source_url, news_id, crawled_at)
            VALUES
                (#{region}, #{segment}, #{metricCode}, #{period}, #{value}, #{unit}, #{direction},
                 #{isForecast}, #{sourceCode}, #{sourceUrl}, #{newsId}, #{crawledAt})
            ON DUPLICATE KEY UPDATE
                value = VALUES(value),
                unit = VALUES(unit),
                direction = VALUES(direction),
                source_url = VALUES(source_url),
                news_id = COALESCE(VALUES(news_id), news_id),
                crawled_at = VALUES(crawled_at)
            """)
    int upsert(@Param("region") String region,
               @Param("segment") String segment,
               @Param("metricCode") String metricCode,
               @Param("period") String period,
               @Param("value") BigDecimal value,
               @Param("unit") String unit,
               @Param("direction") String direction,
               @Param("isForecast") Integer isForecast,
               @Param("sourceCode") String sourceCode,
               @Param("sourceUrl") String sourceUrl,
               @Param("newsId") String newsId,
               @Param("crawledAt") LocalDateTime crawledAt);

    /** 指定资讯已抽取过的指标数（>0 视为已处理，幂等跳过） */
    @Select("SELECT COUNT(*) FROM cp_market_metric WHERE news_id = #{newsId}")
    long countByNewsId(@Param("newsId") String newsId);
}
