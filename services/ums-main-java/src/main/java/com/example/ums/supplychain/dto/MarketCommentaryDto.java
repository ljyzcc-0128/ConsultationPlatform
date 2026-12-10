package com.example.ums.supplychain.dto;

import java.time.LocalDate;

/** 行情点评/趋势文本（数据来源：cp_market_commentary，卓创早间提示正文段落）。 */
public record MarketCommentaryDto(
        String seriesCode,
        LocalDate commentDate,
        String region,
        String summary,
        /** 影响当期市场价格变化的关键因素 */
        String factors,
        /** 趋势预判 */
        String trend,
        String sourceName) {
}
