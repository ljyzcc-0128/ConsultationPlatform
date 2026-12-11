package com.example.ums.content.service;

import com.example.ums.processing.model.MarketMetricMessage;

/** 分析中心市场指标采集加工入库（爬虫经 /internal/ingest 直推，kind=market_metric）。 */
public interface MarketMetricIngestService {

    /**
     * 加工市场指标消息：字段门禁（必填/枚举/数值）→ 区域归一 → 按唯一键幂等 upsert cp_market_metric。
     * 返回成功入库条数；entries 非空但全部处理失败时抛异常（由 /internal/ingest 转 5xx 触发爬虫重推）。
     */
    int ingest(MarketMetricMessage message);
}
