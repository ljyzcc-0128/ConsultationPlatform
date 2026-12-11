package com.example.ums.processing.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;

/**
 * /internal/ingest（kind=market_metric）消息体：分析中心市场指标时序（cp_market_metric）。
 * 依据 分析中心_爬虫结果契约_v1.0.md §2.3 r_market_metric（字段契约冻结）。
 *
 * 任务级消息：一次触发一条，entries 含全部指标点；全指标失败也推送（entries 可为空），
 * 保证 Java 侧能落采集日志（cp_crawler_log）。时间口径：UTC ISO 8601。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MarketMetricMessage(
        String schema_version,
        String event,
        String task_id,
        String fetched_at,
        String source_name,
        String trigger_type,
        String started_at,
        String finished_at,
        Integer fetched,
        Integer failed,
        List<String> errors,
        List<Entry> entries
) {
    /** 一条市场指标（区域×细分×指标×期间×值）。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(
            String region,        // 区域（normalizeRegion 同口径；全球用 global）
            String segment,       // 细分（大储/工商储/户储；全市场留空）
            String metric_code,   // installed_gwh / price_usd_kwh / forecast_gwh
            String period,        // YYYY 或 YYYY-MM
            BigDecimal value,     // 指标值
            String unit,          // GWh / USD_per_kWh
            String direction,     // up/down/flat（可选）
            Boolean is_forecast,  // 是否预测值
            String source_code,   // 信源编码（INT-11 / P-09 等）
            String source_url     // 溯源链接
    ) {}
}
