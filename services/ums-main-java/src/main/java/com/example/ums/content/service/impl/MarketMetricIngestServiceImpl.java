package com.example.ums.content.service.impl;

import com.example.ums.content.service.MarketMetricIngestService;
import com.example.ums.processing.mapper.MarketMetricMapper;
import com.example.ums.processing.model.MarketMetricMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

/**
 * 分析中心市场指标采集加工实现（cp_market_metric，V33）。
 *
 * 门禁（契约冻结）：metric_code ∈ {installed_gwh, price_usd_kwh, forecast_gwh}；
 *   unit ∈ {GWh, USD_per_kWh}；period/value/source_code 必填。
 * 口径：region 复用 MarketQueryServiceImpl.normalizeRegion（前后端一致）；
 *   is_forecast 缺省时按 metric_code=forecast_gwh 推导。
 * 幂等：按唯一键 upsert，重复采集/重推安全。
 * 失败策略：单条校验失败计错误不中断其他条目；entries 非空但全部失败抛异常（转 5xx 触发重推）。
 */
@Service
@RequiredArgsConstructor
public class MarketMetricIngestServiceImpl implements MarketMetricIngestService {

    private static final Logger log = LoggerFactory.getLogger(MarketMetricIngestServiceImpl.class);

    /** 契约枚举（与 分析中心_爬虫结果契约_v1.0.md §2.3 一致，冻结） */
    private static final Set<String> METRIC_CODES = Set.of("installed_gwh", "price_usd_kwh", "forecast_gwh");
    private static final Set<String> UNITS = Set.of("GWh", "USD_per_kWh");
    private static final String METRIC_FORECAST = "forecast_gwh";

    private final MarketMetricMapper marketMetricMapper;

    @Override
    public int ingest(MarketMetricMessage message) {
        List<MarketMetricMessage.Entry> entries = message.entries() == null ? List.of() : message.entries();
        if (entries.isEmpty()) {
            // 爬虫抓取/解析失败（无指标点）：不抛异常，保证采集日志落 FAILED（由下次采集回补）
            log.warn("[market-metric] 消息无指标点 task_id={}", message.task_id());
            return 0;
        }
        int saved = 0;
        int failed = 0;
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (MarketMetricMessage.Entry e : entries) {
            String reason = validate(e);
            if (reason != null) {
                failed++;
                log.warn("[market-metric] 条目丢弃 task_id={} code={} period={} region={}: {}",
                        message.task_id(), e.metric_code(), e.period(), e.region(), reason);
                continue;
            }
            marketMetricMapper.upsert(
                    MarketQueryServiceImpl.normalizeRegion(e.region()),
                    e.segment() == null ? "" : e.segment().trim(),
                    e.metric_code().trim(),
                    e.period().trim(),
                    e.value(),
                    e.unit().trim(),
                    e.direction() == null ? "" : e.direction().trim(),
                    isForecast(e),
                    e.source_code().trim(),
                    e.source_url(),
                    null,
                    now);
            saved++;
        }
        if (saved == 0 && failed > 0) {
            throw new IllegalStateException("市场指标全部加工失败（" + failed + " 条）");
        }
        return saved;
    }

    /** 门禁校验：返回丢弃原因（null=通过）。 */
    private static String validate(MarketMetricMessage.Entry e) {
        if (e == null || e.metric_code() == null || e.metric_code().isBlank()) {
            return "缺少 metric_code";
        }
        if (!METRIC_CODES.contains(e.metric_code().trim())) {
            return "未知 metric_code: " + e.metric_code();
        }
        if (e.period() == null || e.period().isBlank()) {
            return "缺少 period";
        }
        if (e.value() == null) {
            return "缺少 value";
        }
        if (e.unit() == null || e.unit().isBlank()) {
            return "缺少 unit";
        }
        if (!UNITS.contains(e.unit().trim())) {
            return "未知 unit: " + e.unit();
        }
        if (e.source_code() == null || e.source_code().isBlank()) {
            return "缺少 source_code";
        }
        return null;
    }

    /** is_forecast：显式值优先；缺省时按 metric_code=forecast_gwh 推导。 */
    private static Integer isForecast(MarketMetricMessage.Entry e) {
        boolean forecast = e.is_forecast() != null
                ? e.is_forecast()
                : METRIC_FORECAST.equals(e.metric_code().trim());
        return forecast ? 1 : 0;
    }
}
