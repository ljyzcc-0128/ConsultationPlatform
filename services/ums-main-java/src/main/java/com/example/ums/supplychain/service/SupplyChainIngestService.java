package com.example.ums.supplychain.service;

import com.example.ums.supplychain.model.GfexWbillMessage;
import com.example.ums.supplychain.model.QuoteMessage;

/** 供应链采集数据加工入库（爬虫经 /internal/ingest 直推，原 MQ 消费链路已移除）。 */
public interface SupplyChainIngestService {

    /**
     * 加工任务级仓单消息：一致性校验 → 指标序列/数据点 upsert → 异动事件 → 采集任务日志。
     * 返回成功入库条数；全部数据点处理失败时抛异常（由 /internal/ingest 转 5xx 触发爬虫重推）。
     */
    int ingest(GfexWbillMessage message);

    /**
     * 加工 SMM 报价消息：数值有效性校验 → 指标序列/数据点 upsert
     * → 价格异动事件（PRICE_CHANGE，涨跌幅分档口径同仓单）→ 采集任务日志。
     * 返回成功入库条数；全部数据点处理失败时抛异常。
     */
    int ingestSmm(QuoteMessage message);

    /**
     * 加工卓创报价消息：同 SMM 口径（区域华东）。
     */
    int ingestSci99(QuoteMessage message);
}
