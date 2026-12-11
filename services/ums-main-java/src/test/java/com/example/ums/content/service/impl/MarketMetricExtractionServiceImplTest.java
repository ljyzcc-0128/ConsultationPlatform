package com.example.ums.content.service.impl;

import com.example.ums.content.service.impl.MarketMetricExtractionServiceImpl.ExtractedMetric;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 市场指标抽取口径归一单测（排期#13）：metric_code/unit/period/direction/is_forecast 归一。
 * 仅覆盖纯函数口径（LLM 调用与落库走集成验证）。
 */
class MarketMetricExtractionServiceImplTest {

    @Test
    void normalizeMetricCode_acceptsEnumAndVariants() {
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode("installed_gwh"))
                .isEqualTo("installed_gwh");
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode("新增装机容量（GWh）"))
                .isEqualTo("installed_gwh");
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode("均价 USD/kWh"))
                .isEqualTo("price_usd_kwh");
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode("预测装机"))
                .isEqualTo("forecast_gwh");
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode("forecast"))
                .isEqualTo("forecast_gwh");
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode("无关描述")).isNull();
        assertThat(MarketMetricExtractionServiceImpl.normalizeMetricCode(null)).isNull();
    }

    @Test
    void unitOf_derivedFromMetricCode() {
        assertThat(MarketMetricExtractionServiceImpl.unitOf("price_usd_kwh")).isEqualTo("USD_per_kWh");
        assertThat(MarketMetricExtractionServiceImpl.unitOf("installed_gwh")).isEqualTo("GWh");
        assertThat(MarketMetricExtractionServiceImpl.unitOf("forecast_gwh")).isEqualTo("GWh");
    }

    @Test
    void normalizePeriod_acceptsYearAndMonth() {
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod("2024")).isEqualTo("2024");
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod("2024-03")).isEqualTo("2024-03");
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod("2024年")).isEqualTo("2024");
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod("2024/03")).isEqualTo("2024-03");
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod("2024-3")).isNull();
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod("去年")).isNull();
        assertThat(MarketMetricExtractionServiceImpl.normalizePeriod(null)).isNull();
    }

    @Test
    void normalizeDirection_mapsChineseAndEnglish() {
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection("上涨")).isEqualTo("up");
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection("up")).isEqualTo("up");
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection("下降")).isEqualTo("down");
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection("down")).isEqualTo("down");
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection("持平")).isEqualTo("flat");
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection(null)).isEmpty();
        assertThat(MarketMetricExtractionServiceImpl.normalizeDirection("上涨但幅度未知")).isEqualTo("up");
    }

    @Test
    void isForecast_explicitOrDerived() {
        assertThat(MarketMetricExtractionServiceImpl.isForecast(
                metric(null), "forecast_gwh")).isEqualTo(1);
        assertThat(MarketMetricExtractionServiceImpl.isForecast(
                metric(null), "installed_gwh")).isEqualTo(0);
        assertThat(MarketMetricExtractionServiceImpl.isForecast(
                metric(true), "installed_gwh")).isEqualTo(1);
        assertThat(MarketMetricExtractionServiceImpl.isForecast(
                metric(false), "forecast_gwh")).isEqualTo(0);
    }

    private static ExtractedMetric metric(Boolean isForecast) {
        return new ExtractedMetric("n-1", "中国", "大储", "forecast_gwh",
                "2024", 100.0, "GWh", null, isForecast, 0.9);
    }
}
