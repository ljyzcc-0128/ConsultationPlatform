package com.example.ums.content.service.impl;

import com.example.ums.content.dto.DailyBriefData;
import com.example.ums.content.dto.HomeOverviewDto;
import com.example.ums.content.dto.HomeOverviewDto.CompetitorMoveItem;
import com.example.ums.content.dto.HomeOverviewDto.ForecastAccuracyItem;
import com.example.ums.content.dto.HomeOverviewDto.GrowthSignal;
import com.example.ums.content.dto.HomeOverviewDto.GrowthSignal.GrowthPoint;
import com.example.ums.content.dto.HomeOverviewDto.InsightItem;
import com.example.ums.content.dto.HomeOverviewDto.Kpis;
import com.example.ums.content.dto.HomeOverviewDto.Kpis.CountKpi;
import com.example.ums.content.dto.HomeOverviewDto.Kpis.EventKpi;
import com.example.ums.content.dto.HomeOverviewDto.Kpis.MarketKpi;
import com.example.ums.content.dto.HomeOverviewDto.Kpis.PriceKpi;
import com.example.ums.content.dto.HomeOverviewDto.Lithium;
import com.example.ums.content.dto.HomeOverviewDto.Lithium.ForecastSeries;
import com.example.ums.content.dto.HomeOverviewDto.Lithium.PricePoint;
import com.example.ums.content.dto.HomeOverviewDto.Outlook;
import com.example.ums.content.dto.HomeOverviewDto.ProjectItem;
import com.example.ums.content.service.AnalysisHomeQueryService;
import com.example.ums.processing.mapper.AnalysisHomeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分析中心·首页聚合实现：AnalysisHomeMapper 聚合行（Map 别名列）→ 类型化 DTO。
 *
 * <p>KPI 市场规模为演示常量（isDemo=true）；锂价周环比/月环比由服务层按
 * 历史点计算（周环比=相邻两点，月环比=约 30 天前最近一点）；AI 研判、
 * 政策变化、竞对异动为真实管道数据；锂价/预测表现/增长信号/项目机会为演示种子。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnalysisHomeQueryServiceImpl implements AnalysisHomeQueryService {

    /** 碳酸锂指标单位（lic-lc 序列元数据口径；KPI 卡按元/吨展示由前端换算） */
    private static final String LITHIUM_UNIT = "万元/吨";
    /** KPI 市场规模演示常量：2026E 全球储能市场规模（GWh 新增装机口径）+ 同比 */
    private static final double MARKET_SIZE_VALUE = 435.2;
    private static final String MARKET_SIZE_UNIT = "GWh";
    private static final double MARKET_SIZE_YOY_PCT = 28.6;
    /** KPI 项目机会数同比（演示常量） */
    private static final double PROJECTS_YOY_PCT = 12.4;
    /** 政策关键变化 / 供应链 AI 观点取条数 / 竞对异动取条数 / 重点机会表取条数 */
    private static final int POLICY_CHANGES_LIMIT = 2;
    private static final int SUPPLY_CHAIN_VIEWS_LIMIT = 3;
    private static final int COMPETITOR_MOVES_LIMIT = 3;
    private static final int TOP_PROJECTS_LIMIT = 3;

    private final AnalysisHomeMapper mapper;
    private final ObjectMapper objectMapper;

    @Override
    public HomeOverviewDto overview() {
        Kpis kpis = buildKpis();
        return new HomeOverviewDto(
                LocalDateTime.now(ZoneOffset.UTC)
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                kpis,
                buildOutlook(),
                buildLithium(kpis.lithiumPrice()),
                buildForecastAccuracy(),
                buildPolicyChanges(),
                buildSupplyChainViews(),
                buildCompetitorMoves(),
                buildGrowthSignals(),
                buildProjects());
    }

    /* ---------------- KPI 行 ---------------- */

    private Kpis buildKpis() {
        // 重要竞对动态（近 30 天，真实统计）
        long competitorCount = 0;
        long competitorP1 = 0;
        Map<String, Object> competitorRow = mapper.selectCompetitorEvents30d();
        if (competitorRow != null) {
            competitorCount = toLong(competitorRow.get("cnt"));
            competitorP1 = toLong(competitorRow.get("p1Cnt"));
        }

        // 重要政策更新（近 30 天，真实统计）
        long policyCount = 0;
        Map<String, Object> policyRow = mapper.selectPolicyNews30d();
        if (policyRow != null) {
            policyCount = toLong(policyRow.get("cnt"));
        }

        // 碳酸锂均价：最新历史点 + 周环比/月环比（服务层计算）
        List<PricePoint> history = toPricePoints(mapper.selectLithiumHistory());
        Double lithiumValue = history.isEmpty() ? null : history.get(history.size() - 1).value();
        Double wowPct = pctChange(history, 1);
        Double momPct = pctChange(history, 30);

        return new Kpis(
                new EventKpi(competitorCount, competitorP1, false),
                new CountKpi(policyCount, null, false),
                new MarketKpi(MARKET_SIZE_VALUE, MARKET_SIZE_UNIT, MARKET_SIZE_YOY_PCT, true),
                new CountKpi(mapper.countProjects(), PROJECTS_YOY_PCT, true),
                new PriceKpi(lithiumValue, LITHIUM_UNIT, wowPct, momPct, true));
    }

    /* ---------------- 产业态势研判 ---------------- */

    private Outlook buildOutlook() {
        Map<String, Object> row = mapper.selectLatestDailyBrief();
        if (row == null) {
            return null;
        }
        return new Outlook(
                toDateString(row.get("statDate")),
                (String) row.get("dimension"),
                (String) row.get("summary"),
                (String) row.get("judgment"),
                parseStringArray(row.get("keyInsights")),
                toDateTimeString(row.get("generatedAt")));
    }

    /* ---------------- 完整研判页 ---------------- */

    @Override
    public DailyBriefData dailyBrief(LocalDate date) {
        List<String> availableDates = mapper.selectDailyBriefDates().stream()
                .map(LocalDate::toString)
                .toList();
        LocalDate statDate = date != null ? date
                : (availableDates.isEmpty() ? null : LocalDate.parse(availableDates.get(0)));
        List<DailyBriefData.Brief> briefs = new ArrayList<>();
        if (statDate != null) {
            for (Map<String, Object> row : mapper.selectDailyBriefByDate(statDate)) {
                Object newsCount = row.get("newsCount");
                briefs.add(new DailyBriefData.Brief(
                        (String) row.get("dimension"),
                        (String) row.get("summary"),
                        (String) row.get("judgment"),
                        parseStringArray(row.get("keyInsights")),
                        parseStringArray(row.get("focusItems")),
                        parseStringArray(row.get("actions")),
                        newsCount == null ? null : ((Number) newsCount).intValue(),
                        (String) row.get("status"),
                        (String) row.get("errorSummary"),
                        (String) row.get("aiModel"),
                        toDateTimeString(row.get("generatedAt"))));
            }
        }
        return new DailyBriefData(statDate == null ? null : statDate.toString(), briefs, availableDates);
    }

    /* ---------------- 供应链动态·碳酸锂 ---------------- */

    private Lithium buildLithium(PriceKpi priceKpi) {
        List<PricePoint> history = toPricePoints(mapper.selectLithiumHistory());

        // 机构预测：按机构分组（查询已按 org + date 排序）
        Map<String, List<PricePoint>> byOrg = new LinkedHashMap<>();
        for (Map<String, Object> row : mapper.selectLithiumForecasts()) {
            byOrg.computeIfAbsent((String) row.get("org"), k -> new ArrayList<>())
                    .add(new PricePoint(toDateString(row.get("pointDate")), toDouble(row.get("value"))));
        }
        List<ForecastSeries> forecasts = byOrg.entrySet().stream()
                .map(e -> new ForecastSeries(e.getKey(), e.getValue()))
                .toList();

        // 价格卡与趋势卡共用历史点（若历史为空则价格卡口径失效，返回空结构由前端兜底）
        return (priceKpi != null && priceKpi.value() != null) || !history.isEmpty()
                ? new Lithium(LITHIUM_UNIT, history, forecasts)
                : new Lithium(LITHIUM_UNIT, List.of(), List.of());
    }

    /* ---------------- 机构预测表现 ---------------- */

    private List<ForecastAccuracyItem> buildForecastAccuracy() {
        List<ForecastAccuracyItem> items = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectForecastAccuracy()) {
            items.add(new ForecastAccuracyItem(
                    (String) row.get("orgName"),
                    (String) row.get("stance"),
                    (int) toLong(row.get("correctCount")),
                    (int) toLong(row.get("wrongCount")),
                    toDouble(row.get("accuracyPct")),
                    (String) row.get("evalPeriod"),
                    toBool(row.get("isDemo"))));
        }
        return items;
    }

    /* ---------------- 政策与合规·关键变化 ---------------- */

    private List<InsightItem> buildPolicyChanges() {
        return buildInsightItems("政策与监管", POLICY_CHANGES_LIMIT);
    }

    /* ---------------- 供应链 AI 观点与影响 ---------------- */

    /** 供应链观点：cp_industry_insight 竞争格局与供应链类（锂价区"AI 观点与影响"） */
    private List<InsightItem> buildSupplyChainViews() {
        return buildInsightItems("竞争格局与供应链", SUPPLY_CHAIN_VIEWS_LIMIT);
    }

    /** 分类情报公共装配（insightId 可跳转 A–I 详情页） */
    private List<InsightItem> buildInsightItems(String category, int limit) {
        List<InsightItem> items = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectInsightsByCategory(category, limit)) {
            items.add(new InsightItem(
                    (String) row.get("insightId"),
                    (String) row.get("title"),
                    (String) row.get("summary"),
                    (String) row.get("region"),
                    toDateString(row.get("eventDate")),
                    (String) row.get("importance")));
        }
        return items;
    }

    /* ---------------- 行业与竞品·核心竞对异动 ---------------- */

    private List<CompetitorMoveItem> buildCompetitorMoves() {
        List<CompetitorMoveItem> items = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectCompetitorMoves(COMPETITOR_MOVES_LIMIT)) {
            items.add(new CompetitorMoveItem(
                    toLong(row.get("id")),
                    (String) row.get("companyName"),
                    (String) row.get("eventType"),
                    (String) row.get("title"),
                    (String) row.get("summary"),
                    (String) row.get("importance"),
                    toDateString(row.get("eventDate")),
                    toBool(row.get("isDemo"))));
        }
        return items;
    }

    /* ---------------- 市场规模·关键增长信号 ---------------- */

    private List<GrowthSignal> buildGrowthSignals() {
        // 按序列分组（查询已按 series_code + date 排序）
        Map<String, List<GrowthPoint>> pointsByCode = new LinkedHashMap<>();
        for (Map<String, Object> row : mapper.selectGrowthPoints()) {
            pointsByCode.computeIfAbsent((String) row.get("seriesCode"), k -> new ArrayList<>())
                    .add(new GrowthPoint(toDateString(row.get("pointDate")), toDouble(row.get("value"))));
        }
        List<GrowthSignal> signals = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectGrowthSeries()) {
            String code = (String) row.get("code");
            List<GrowthPoint> points = pointsByCode.getOrDefault(code, List.of());
            Double latest = points.isEmpty() ? null : points.get(points.size() - 1).pct();
            signals.add(new GrowthSignal(code, (String) row.get("name"), latest, points));
        }
        return signals;
    }

    /* ---------------- 项目与机会 ---------------- */

    private List<ProjectItem> buildProjects() {
        List<ProjectItem> items = new ArrayList<>();
        for (Map<String, Object> row : mapper.selectTopProjects(TOP_PROJECTS_LIMIT)) {
            items.add(new ProjectItem(
                    (String) row.get("projectName"),
                    (String) row.get("country"),
                    (String) row.get("scenario"),
                    toDouble(row.get("capacityMwh")),
                    (String) row.get("stage"),
                    toLong(row.get("attention")),
                    toDateString(row.get("eventDate")),
                    toBool(row.get("isDemo"))));
        }
        return items;
    }

    /* ---------------- 工具方法 ---------------- */

    /** Map 行 → 价格点列表（按日期升序输入） */
    private List<PricePoint> toPricePoints(List<Map<String, Object>> rows) {
        List<PricePoint> points = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Double value = toDouble(row.get("value"));
            if (value != null) {
                points.add(new PricePoint(toDateString(row.get("pointDate")), value));
            }
        }
        return points;
    }

    /**
     * 环比增幅（%）：末点相对 lookbackDays 天前最近一点（lookbackDays=1 即周序列的周环比）。
     * 数据不足或基期为 0 时返回 null。
     */
    private Double pctChange(List<PricePoint> history, int lookbackDays) {
        if (history.size() < 2) {
            return null;
        }
        PricePoint last = history.get(history.size() - 1);
        LocalDate threshold = LocalDate.parse(last.date()).minusDays(lookbackDays);
        PricePoint base = null;
        for (int i = history.size() - 2; i >= 0; i--) {
            if (!LocalDate.parse(history.get(i).date()).isAfter(threshold)) {
                base = history.get(i);
                break;
            }
        }
        if (base == null || base.value() == 0) {
            return null;
        }
        return round1((last.value() - base.value()) / base.value() * 100);
    }

    private Double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** JSON 字符串数组解析（失败回退空列表，AI 字段允许缺省） */
    private List<String> parseStringArray(Object value) {
        if (!(value instanceof String json) || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, objectMapper.getTypeFactory()
                    .constructCollectionType(List.class, String.class));
        } catch (Exception e) {
            log.warn("分析首页 JSON 数组解析失败，回退空列表：{}", e.getMessage());
            return List.of();
        }
    }

    private String toDateString(Object value) {
        return value == null ? null : String.valueOf(value).substring(0, 10);
    }

    /** DATETIME → "yyyy-MM-dd HH:mm"（UTC 生成时间口径展示） */
    private String toDateTimeString(Object value) {
        return value == null ? null
                : String.valueOf(value).replace('T', ' ').substring(0, Math.min(16, String.valueOf(value).length()));
    }

    private long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private Double toDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : null;
    }

    private boolean toBool(Object value) {
        return value instanceof Number n && n.longValue() == 1;
    }
}
