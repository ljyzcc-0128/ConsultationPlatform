package com.example.ums.supplychain.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.supplychain.model.CpMarketCommentary;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** 行情点评/趋势文本 Mapper。 */
@Mapper
public interface MarketCommentaryMapper extends BaseMapper<CpMarketCommentary> {

    /** 幂等 upsert：同 (序列, 日期, 区域) 重复采集时覆盖文本（保留每日历史） */
    @Insert("""
            INSERT INTO cp_market_commentary
                (series_code, comment_date, region, summary, factors, trend, source_name)
            VALUES (#{seriesCode}, #{commentDate}, #{region}, #{summary}, #{factors}, #{trend}, #{sourceName})
            ON DUPLICATE KEY UPDATE
                summary = VALUES(summary),
                factors = VALUES(factors),
                trend = VALUES(trend),
                source_name = VALUES(source_name)
            """)
    int upsert(CpMarketCommentary row);
}
