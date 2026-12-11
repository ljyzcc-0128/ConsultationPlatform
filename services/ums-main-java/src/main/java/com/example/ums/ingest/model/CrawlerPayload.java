package com.example.ums.ingest.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/**
 * 爬虫推送的采集结果统一请求体（POST /internal/ingest，替代原 RabbitMQ 消息契约）。
 *
 * kind 区分五类任务：
 * - news：items 为资讯条目（对齐原 raw.item.fetched.item 字段）
 * - wbill / smm / sci99：entries 为供应链数据点（对齐原 supplychain.*.fetched 消息体）
 * - market_metric：entries 为分析中心市场指标（r_market_metric，落 cp_market_metric）
 * 字段保持爬虫侧 snake_case 口径；时间为 UTC ISO 8601。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CrawlerPayload(
        String kind,
        String schema_version,
        String event,
        String task_id,
        String source_code,
        String source_name,
        String fetched_at,
        String trigger_type,
        String started_at,
        String finished_at,
        Integer fetched,
        Integer failed,
        /** 爬虫侧抓取/推送失败明细：[{variety|metric|url|stage, error}] */
        List<Map<String, Object>> errors,
        /** kind=news 时的资讯条目 */
        List<Map<String, Object>> items,
        /** kind=wbill/smm/sci99 时的数据点 */
        List<Map<String, Object>> entries,
        /** kind=sci99 时的正文文章级文本（点评/关键因素/趋势预判），其余为空 */
        Map<String, Object> commentary
) {
    public static final String KIND_NEWS = "news";
    public static final String KIND_WBILL = "wbill";
    public static final String KIND_SMM = "smm";
    public static final String KIND_SCI99 = "sci99";
    public static final String KIND_MARKET_METRIC = "market_metric";
}
