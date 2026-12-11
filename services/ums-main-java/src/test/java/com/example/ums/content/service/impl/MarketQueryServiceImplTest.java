package com.example.ums.content.service.impl;

import com.example.ums.content.dto.MarketOverviewDto.InstalledPoint;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 市场规模与趋势·装机趋势序列组装单测（排期#15）：排序、同期间实际值优先、同比、预测标记、脏数据丢弃。
 * 仅覆盖纯函数口径（MyBatis 读取与页面渲染走集成/前端验证）。
 */
class MarketQueryServiceImplTest {

    @Test
    void assemble_ordersByPeriodAndComputesYoy() {
        List<InstalledPoint> points = MarketQueryServiceImpl.assembleInstalledSeries(List.of(
                row("2025", 168.2, "installed_gwh", false),
                row("2023", 100.0, "installed_gwh", false),
                row("2024", 120.5, "installed_gwh", false)));

        assertThat(points).extracting(InstalledPoint::period).containsExactly("2023", "2024", "2025");
        assertThat(points.get(0).yoyPct()).isNull();          // 首期无基准
        assertThat(points.get(1).yoyPct()).isEqualTo(20.5);   // (120.5-100)/100
        assertThat(points.get(2).yoyPct()).isEqualTo(39.6);   // (168.2-120.5)/120.5
        assertThat(points).allMatch(p -> !p.forecast());
        assertThat(points.get(2).unit()).isEqualTo("GWh");
    }

    @Test
    void assemble_actualWinsOverForecastForSamePeriod() {
        // 同期间预测值先到、实际值后到：保留实际值且 forecast=false
        List<InstalledPoint> points = MarketQueryServiceImpl.assembleInstalledSeries(List.of(
                row("2025", 168.2, "installed_gwh", false),
                row("2025", 170.0, "forecast_gwh", true)));

        assertThat(points).hasSize(1);
        assertThat(points.get(0).value()).isEqualTo(168.2);
        assertThat(points.get(0).forecast()).isFalse();
    }

    @Test
    void assemble_marksForecastAndSkipsInvalidRows() {
        List<InstalledPoint> points = MarketQueryServiceImpl.assembleInstalledSeries(List.of(
                row("2024", 120.5, "installed_gwh", false),
                row("2026", 210.0, "forecast_gwh", false),    // metric_code 判定预测
                row("2027", 250.0, "installed_gwh", true),    // is_forecast 判定预测
                row(null, 1.0, "installed_gwh", false),       // 无 period 丢弃
                row("2028", null, "installed_gwh", false)));  // 无 value 丢弃

        assertThat(points).extracting(InstalledPoint::period).containsExactly("2024", "2026", "2027");
        assertThat(points).extracting(InstalledPoint::forecast).containsExactly(false, true, true);
    }

    @Test
    void assemble_emptyWhenNoRows() {
        assertThat(MarketQueryServiceImpl.assembleInstalledSeries(List.of())).isEmpty();
    }

    private static Map<String, Object> row(String period, Double value, String metricCode, boolean isForecast) {
        Map<String, Object> m = new HashMap<>();
        m.put("period", period);
        m.put("value", value);
        m.put("unit", "GWh");
        m.put("metricCode", metricCode);
        m.put("isForecast", isForecast);
        return m;
    }
}
