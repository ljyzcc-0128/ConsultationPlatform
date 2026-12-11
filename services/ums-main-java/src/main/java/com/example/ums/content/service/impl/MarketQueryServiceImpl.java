package com.example.ums.content.service.impl;

import com.example.ums.content.dto.AnalysisInsightDto;
import com.example.ums.content.dto.MarketOverviewDto;
import com.example.ums.content.dto.MarketOverviewDto.CategoryItem;
import com.example.ums.content.dto.MarketOverviewDto.Kpi;
import com.example.ums.content.dto.MarketOverviewDto.Observation;
import com.example.ums.content.dto.MarketOverviewDto.ProductItem;
import com.example.ums.content.dto.MarketOverviewDto.RegionItem;
import com.example.ums.content.dto.MarketOverviewDto.SegmentItem;
import com.example.ums.content.dto.MarketOverviewDto.StructureItem;
import com.example.ums.content.dto.MarketOverviewDto.TrendItem;
import com.example.ums.content.service.AnalysisInsightReader;
import com.example.ums.content.service.MarketQueryService;
import com.example.ums.processing.mapper.MarketMapper;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 市场规模与趋势聚合实现：MarketMapper 行（Map 别名列）→ 类型化 DTO。
 *
 * <p>口径全部来自信源事件聚合（cp_competitor_event，is_demo=0 且 PUBLISHED）：
 * 主口径「签约/中标容量」；区域按归一后国家/地区汇总（自由文本 region → 归一），
 * 事件类型结构、细分结构、事件类型 × 细分矩阵、月度趋势均由事件容量聚合。
 * 产品容量段读 cp_product_spec 静态规格；市场观察取每日分析 + 事件级洞察。
 *
 * <p>时间窗口（range=30d/90d/365d/all，缺省 90d）只作用于事件类模块；
 * 环比取「上一等长窗口」，无同期数据时返回 null（前端展示「—」）。
 */
@Service
@RequiredArgsConstructor
public class MarketQueryServiceImpl implements MarketQueryService {

    /** 计入容量口径的事件类型（含扩产：扩产常披露规划容量） */
    private static final Set<String> CAPACITY_CATEGORIES = Set.of("签约", "订单", "中标", "出货", "扩产");
    /** 主口径（签约/中标）事件类型 */
    private static final Set<String> CONTRACT_CATEGORIES = Set.of("签约", "中标");
    /** 市场观察取事件级洞察条数 */
    private static final int INSIGHT_LIMIT = 6;
    /** 细分口径固定三档（与前端筛选一致） */
    private static final List<String> SEGMENTS = List.of("大储", "工商储", "户储");
    /** 环比最小有效基数（MWh）：上一周期容量低于此值视为无有效基准，不计算环比（避免小基数放大） */
    private static final double MIN_BASELINE_MWH = 1.0;

    /** 省份/城市关键词 → 归入中国（自由文本 region 归一用） */
    private static final List<String> CHINA_HINTS = List.of(
            "中国", "北京", "上海", "天津", "重庆", "河北", "山西", "辽宁", "吉林", "黑龙江",
            "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南", "湖北", "湖南", "广东",
            "海南", "四川", "贵州", "云南", "陕西", "甘肃", "青海", "内蒙古", "广西", "西藏",
            "宁夏", "新疆", "香港", "澳门", "台湾", "宁德", "郴州", "滨州", "深圳", "常州",
            "苏州", "杭州", "合肥", "成都", "武汉", "西安", "南京", "无锡", "宁波");
    /** 国家/地区别名 → 标准名（自由文本 region 归一用） */
    private static final Map<String, String> COUNTRY_ALIAS = Map.ofEntries(
            Map.entry("沙特", "沙特阿拉伯"),
            Map.entry("澳大利亚", "澳大利亚"),
            Map.entry("澳洲", "澳大利亚"),
            Map.entry("智利", "智利"),
            Map.entry("泰国", "泰国"),
            Map.entry("土耳其", "土耳其"),
            Map.entry("英国", "英国"),
            Map.entry("法国", "法国"),
            Map.entry("德国", "德国"),
            Map.entry("西班牙", "西班牙"),
            Map.entry("意大利", "意大利"),
            Map.entry("荷兰", "荷兰"),
            Map.entry("印度", "印度"),
            Map.entry("日本", "日本"),
            Map.entry("韩国", "韩国"),
            Map.entry("越南", "越南"),
            Map.entry("巴西", "巴西"),
            Map.entry("美国", "美国"),
            Map.entry("北美", "北美"),
            Map.entry("阿联酋", "阿联酋"),
            Map.entry("迪拜", "阿联酋"),
            Map.entry("南非", "南非"),
            // 主要储能出海市场（C1-d 区域覆盖扩充）
            Map.entry("加拿大", "加拿大"),
            Map.entry("墨西哥", "墨西哥"),
            Map.entry("波兰", "波兰"),
            Map.entry("匈牙利", "匈牙利"),
            Map.entry("罗马尼亚", "罗马尼亚"),
            Map.entry("希腊", "希腊"),
            Map.entry("瑞典", "瑞典"),
            Map.entry("丹麦", "丹麦"),
            Map.entry("挪威", "挪威"),
            Map.entry("芬兰", "芬兰"),
            Map.entry("葡萄牙", "葡萄牙"),
            Map.entry("比利时", "比利时"),
            Map.entry("瑞士", "瑞士"),
            Map.entry("奥地利", "奥地利"),
            Map.entry("爱尔兰", "爱尔兰"),
            Map.entry("乌克兰", "乌克兰"),
            Map.entry("马来西亚", "马来西亚"),
            Map.entry("印度尼西亚", "印度尼西亚"),
            Map.entry("印尼", "印度尼西亚"),
            Map.entry("菲律宾", "菲律宾"),
            Map.entry("新加坡", "新加坡"),
            Map.entry("巴基斯坦", "巴基斯坦"),
            Map.entry("乌兹别克斯坦", "乌兹别克斯坦"),
            Map.entry("哈萨克斯坦", "哈萨克斯坦"),
            Map.entry("埃及", "埃及"),
            Map.entry("摩洛哥", "摩洛哥"),
            Map.entry("肯尼亚", "肯尼亚"),
            Map.entry("尼日利亚", "尼日利亚"),
            Map.entry("阿根廷", "阿根廷"),
            Map.entry("哥伦比亚", "哥伦比亚"),
            Map.entry("秘鲁", "秘鲁"),
            Map.entry("中东", "中东"),
            Map.entry("东南亚", "东南亚"),
            Map.entry("亚太", "亚太"),
            Map.entry("拉美", "拉美"),
            Map.entry("南美", "拉美"),
            Map.entry("非洲", "非洲"),
            Map.entry("中亚", "中亚"),
            Map.entry("东欧", "东欧"));
    /** 国家/地区别名匹配顺序（按别名长度降序，避免「印度」误命中「印度尼西亚」等短词包含） */
    private static final List<Map.Entry<String, String>> COUNTRY_ALIAS_ORDERED =
            COUNTRY_ALIAS.entrySet().stream()
                    .sorted(Comparator.comparingInt(
                            (Map.Entry<String, String> e) -> e.getKey().length()).reversed())
                    .toList();

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final MarketMapper marketMapper;
    /** 卡片级 AI 分析读侧（只读最近一次成功记录，零 LLM 调用；未生成返回 null） */
    private final AnalysisInsightReader analysisInsightReader;

    @Override
    public MarketOverviewDto overview(String region, String segment, String range) {
        Window win = resolveWindow(range);
        // 一次取全量真实事件，窗口与筛选在服务层处理（数据量小，避免多次查询）
        List<EventRow> all = new ArrayList<>();
        for (Map<String, Object> row : marketMapper.selectEvents(null)) {
            all.add(toEventRow(row));
        }
        List<EventRow> current = filter(all, win.from(), win.to(), region, segment);
        Double momPct = win.days() != null ? momPct(all, win, region, segment) : null;

        List<RegionItem> regions = aggregateRegions(current);
        List<SegmentItem> segments = aggregateSegments(current);
        List<CategoryItem> categories = aggregateCategories(current);
        List<StructureItem> structures = aggregateStructures(current);

        List<Kpi> kpis = buildKpis(current, regions, segments, momPct, win);
        List<TrendItem> trend = buildTrend(current);
        // 全球新增装机年度序列（cp_market_metric 真实值 + 预测基线）：卡6「装机趋势」权威口径
        List<MarketOverviewDto.InstalledPoint> installedTrend = buildInstalledTrend();
        List<String> insights = buildInsights(current, regions, segments, categories);
        List<Observation> observations = buildObservations();

        List<ProductItem> products = new ArrayList<>();
        for (Map<String, Object> row : marketMapper.selectProducts()) {
            products.add(new ProductItem(
                    (String) row.get("companyName"),
                    (String) row.get("productName"),
                    (String) row.get("productType"),
                    (String) row.get("segment"),
                    toDouble(row.get("capacityValue")),
                    (String) row.get("capacityUnit")));
        }

        // 卡片级 AI 分析（读侧零 LLM；未生成时 analysis 为 null，前端回退静态洞察）
        AnalysisInsightDto analysis = analysisInsightReader.getLatest("market_trend");
        AnalysisInsightDto forecastCard = analysisInsightReader.getLatest("market_forecast");
        AnalysisInsightDto annotationCard = analysisInsightReader.getLatest("market_kpi_annotation");
        AnalysisInsightDto.Forecast forecast = forecastCard != null ? forecastCard.forecast() : null;
        List<AnalysisInsightDto.Annotation> kpiAnnotations =
                annotationCard != null ? annotationCard.annotations() : List.of();

        return new MarketOverviewDto(false,
                new MarketOverviewDto.RangeInfo(win.code(), win.label(),
                        win.from() != null ? win.from().toString() : null, win.to().toString()),
                kpis, categories, regions, segments, structures, products, trend, installedTrend, insights, observations,
                analysis, forecast, kpiAnnotations);
    }

    /* ---------------- 聚合 ---------------- */

    /** 区域排行：归一后按容量倒序（仅含容量>0 的事件） */
    private List<RegionItem> aggregateRegions(List<EventRow> rows) {
        Map<String, double[]> mwh = new LinkedHashMap<>();
        Map<String, long[]> cnt = new LinkedHashMap<>();
        for (EventRow r : rows) {
            if (r.mwh() == null || r.mwh() <= 0) {
                continue;
            }
            String region = normalizeRegion(r.region());
            mwh.computeIfAbsent(region, k -> new double[1])[0] += r.mwh();
            cnt.computeIfAbsent(region, k -> new long[1])[0]++;
        }
        double total = mwh.values().stream().mapToDouble(a -> a[0]).sum();
        List<RegionItem> items = new ArrayList<>();
        mwh.forEach((region, v) -> items.add(new RegionItem(region, round2(v[0]),
                cnt.get(region)[0], total > 0 ? round2(v[0] / total * 100.0) : 0.0)));
        items.sort(Comparator.comparingDouble(RegionItem::mwh).reversed());
        return items;
    }

    /** 细分结构：按大储/工商储/户储汇总容量 */
    private List<SegmentItem> aggregateSegments(List<EventRow> rows) {
        Map<String, double[]> mwh = new LinkedHashMap<>();
        Map<String, long[]> cnt = new LinkedHashMap<>();
        for (EventRow r : rows) {
            if (r.mwh() == null || r.mwh() <= 0 || r.segment() == null || r.segment().isBlank()) {
                continue;
            }
            mwh.computeIfAbsent(r.segment(), k -> new double[1])[0] += r.mwh();
            cnt.computeIfAbsent(r.segment(), k -> new long[1])[0]++;
        }
        double total = mwh.values().stream().mapToDouble(a -> a[0]).sum();
        List<SegmentItem> items = new ArrayList<>();
        for (String seg : SEGMENTS) {
            double[] v = mwh.get(seg);
            if (v == null) {
                continue;
            }
            items.add(new SegmentItem(seg, round2(v[0]), cnt.get(seg)[0],
                    total > 0 ? round2(v[0] / total * 100.0) : 0.0));
        }
        return items;
    }

    /** 事件类型容量占比 */
    private List<CategoryItem> aggregateCategories(List<EventRow> rows) {
        Map<String, double[]> mwh = new LinkedHashMap<>();
        Map<String, long[]> cnt = new LinkedHashMap<>();
        for (EventRow r : rows) {
            if (r.mwh() == null || r.mwh() <= 0 || r.category() == null) {
                continue;
            }
            mwh.computeIfAbsent(r.category(), k -> new double[1])[0] += r.mwh();
            cnt.computeIfAbsent(r.category(), k -> new long[1])[0]++;
        }
        double total = mwh.values().stream().mapToDouble(a -> a[0]).sum();
        List<CategoryItem> items = new ArrayList<>();
        mwh.forEach((category, v) -> items.add(new CategoryItem(category, round2(v[0]),
                cnt.get(category)[0], total > 0 ? round2(v[0] / total * 100.0) : 0.0)));
        items.sort(Comparator.comparingDouble(CategoryItem::mwh).reversed());
        return items;
    }

    /** 市场结构矩阵：事件类型 × 细分容量 */
    private List<StructureItem> aggregateStructures(List<EventRow> rows) {
        Map<String, Double> matrix = new LinkedHashMap<>();
        for (EventRow r : rows) {
            if (r.mwh() == null || r.mwh() <= 0 || r.category() == null
                    || r.segment() == null || r.segment().isBlank()) {
                continue;
            }
            matrix.merge(r.category() + "|" + r.segment(), r.mwh(), Double::sum);
        }
        List<StructureItem> items = new ArrayList<>();
        matrix.forEach((key, mwh) -> {
            String[] parts = key.split("\\|", 2);
            items.add(new StructureItem(parts[0], parts[1], round2(mwh)));
        });
        items.sort(Comparator.comparingDouble(StructureItem::mwh).reversed());
        return items;
    }

    /** 月度趋势：容量 + 事件数（按月份升序） */
    private List<TrendItem> buildTrend(List<EventRow> rows) {
        Map<String, double[]> mwh = new TreeMap<>();
        Map<String, long[]> cnt = new TreeMap<>();
        for (EventRow r : rows) {
            if (r.eventDate() == null) {
                continue;
            }
            String month = r.eventDate().format(MONTH_FMT);
            mwh.computeIfAbsent(month, k -> new double[1])[0] += r.mwh() != null ? r.mwh() : 0.0;
            cnt.computeIfAbsent(month, k -> new long[1])[0]++;
        }
        List<TrendItem> items = new ArrayList<>();
        mwh.forEach((month, v) -> items.add(new TrendItem(month, round2(v[0]), cnt.get(month)[0])));
        return items;
    }

    /**
     * 全球新增装机年度序列：cp_market_metric 按 period 聚合（实际值优先于预测值），
     * 同比对上一期；无真实指标时空列表（前端回退事件口径趋势）。
     */
    private List<MarketOverviewDto.InstalledPoint> buildInstalledTrend() {
        return assembleInstalledSeries(marketMapper.selectGlobalInstalledSeries());
    }

    /** 组装全球装机年度序列（包级可见便于单测）：同期间实际值优先，同比对上一期。 */
    static List<MarketOverviewDto.InstalledPoint> assembleInstalledSeries(List<Map<String, Object>> rows) {
        Map<String, Double> values = new TreeMap<>();
        Map<String, Boolean> forecast = new LinkedHashMap<>();
        String unit = null;
        for (Map<String, Object> row : rows) {
            String period = (String) row.get("period");
            Double value = toDouble(row.get("value"));
            if (period == null || value == null) {
                continue;
            }
            boolean isForecast = "forecast_gwh".equals(row.get("metricCode")) || toBool(row.get("isForecast"));
            // 同期间实际值与预测值并存时实际值优先
            if (!values.containsKey(period) || (Boolean.TRUE.equals(forecast.get(period)) && !isForecast)) {
                values.put(period, value);
                forecast.put(period, isForecast);
            }
            String u = (String) row.get("unit");
            if (u != null && !u.isBlank()) {
                unit = u;
            }
        }
        List<MarketOverviewDto.InstalledPoint> items = new ArrayList<>();
        Double prev = null;
        for (Map.Entry<String, Double> e : values.entrySet()) {
            Double yoy = prev != null && prev != 0 ? round1((e.getValue() - prev) / prev * 100.0) : null;
            items.add(new MarketOverviewDto.InstalledPoint(e.getKey(), round2(e.getValue()),
                    unit == null ? "GWh" : unit, yoy, Boolean.TRUE.equals(forecast.get(e.getKey()))));
            prev = e.getValue();
        }
        return items;
    }

    /* ---------------- KPI / 洞察 ---------------- */

    private List<Kpi> buildKpis(List<EventRow> rows, List<RegionItem> regions, List<SegmentItem> segments,
                                Double momPct, Window win) {
        double contractMwh = rows.stream()
                .filter(r -> r.category() != null && CONTRACT_CATEGORIES.contains(r.category())
                        && r.mwh() != null && r.mwh() > 0)
                .mapToDouble(EventRow::mwh).sum();

        List<Kpi> kpis = new ArrayList<>();
        kpis.add(new Kpi("capacity", "本期签约 / 中标容量",
                formatGwh(contractMwh), "GWh", win.label()));
        String momValue = momPct != null ? (momPct >= 0 ? "+" : "") + String.format("%.1f", momPct) + "%" : "—";
        kpis.add(new Kpi("mom", "容量环比", momValue, "", momPct != null ? "较上一周期" : "无同期基准"));
        RegionItem topRegion = regions.isEmpty() ? null : regions.get(0);
        kpis.add(new Kpi("region", "重点区域",
                topRegion != null ? topRegion.region() : "—", "",
                topRegion != null ? "容量占比 " + topRegion.sharePct() + "%" : "暂无区域数据"));
        SegmentItem topSegment = segments.isEmpty() ? null : segments.get(0);
        kpis.add(new Kpi("segment", "主力细分",
                topSegment != null ? topSegment.segment() : "—", "",
                topSegment != null ? "容量占比 " + topSegment.sharePct() + "%" : "暂无细分数据"));
        return kpis;
    }

    /** 服务端按当期数据动态生成洞察要点 */
    private List<String> buildInsights(List<EventRow> rows, List<RegionItem> regions,
                                       List<SegmentItem> segments, List<CategoryItem> categories) {
        List<String> insights = new ArrayList<>();
        long capacityEvents = rows.stream().filter(r -> r.mwh() != null && r.mwh() > 0).count();
        if (!regions.isEmpty()) {
            RegionItem top = regions.get(0);
            insights.add("**" + top.region() + "**以 " + formatGwh(top.mwh()) + " GWh 居区域之首，占本期披露容量 "
                    + top.sharePct() + "%");
        }
        if (!categories.isEmpty()) {
            CategoryItem top = categories.get(0);
            insights.add("**" + top.category() + "**类事件贡献 " + formatGwh(top.mwh()) + " GWh，占本期容量 "
                    + top.sharePct() + "%");
        }
        if (!segments.isEmpty()) {
            SegmentItem top = segments.get(0);
            insights.add("**" + top.segment() + "**为容量主力细分，占比 " + top.sharePct() + "%");
        }
        insights.add("本期共捕获 **" + rows.size() + "** 条信源事件，其中 **" + capacityEvents + "** 条披露明确容量");
        if (regions.isEmpty() && categories.isEmpty()) {
            insights.add("当前窗口暂无披露容量的信源事件，可切换时间范围或筛选条件");
        }
        return insights;
    }

    /** 市场观察：每日分析（市场规模与趋势）+ 事件级洞察 */
    private List<Observation> buildObservations() {
        List<Observation> observations = new ArrayList<>();
        Map<String, Object> brief = marketMapper.selectLatestDailyBrief();
        if (brief != null) {
            observations.add(new Observation("daily", (String) brief.get("dimension"),
                    "每日分析", (String) brief.get("summary"), (String) brief.get("judgment"),
                    toDateString(brief.get("statDate")), null));
        }
        for (Map<String, Object> row : marketMapper.selectMarketInsights(INSIGHT_LIMIT)) {
            observations.add(new Observation("insight", (String) row.get("category"),
                    (String) row.get("title"), (String) row.get("summary"), null,
                    toDateString(row.get("eventDate")), (String) row.get("importance")));
        }
        return observations;
    }

    /* ---------------- 工具 ---------------- */

    /** 环比：上一等长窗口的签约/中标容量（无基准或基数过小返回 null，避免小基数放大） */
    private Double momPct(List<EventRow> all, Window win, String region, String segment) {
        LocalDate curFrom = win.from();
        LocalDate prevFrom = curFrom.minusDays(win.days());
        double current = contractCapacity(filter(all, curFrom, win.to(), region, segment));
        double previous = contractCapacity(filter(all, prevFrom, curFrom, region, segment));
        // 上一周期容量低于最小有效基数时，分母趋零会把环比放大成数千万百分比（失真），
        // 视为「无同期基准」，返回 null，前端展示「—」
        if (previous < MIN_BASELINE_MWH) {
            return null;
        }
        return (current - previous) / previous * 100.0;
    }

    private double contractCapacity(List<EventRow> rows) {
        return rows.stream()
                .filter(r -> r.category() != null && CONTRACT_CATEGORIES.contains(r.category())
                        && r.mwh() != null && r.mwh() > 0)
                .mapToDouble(EventRow::mwh).sum();
    }

    /** 窗口 [from, to) + 区域（归一）/细分筛选 */
    private List<EventRow> filter(List<EventRow> rows, LocalDate from, LocalDate to,
                                  String region, String segment) {
        List<EventRow> result = new ArrayList<>();
        for (EventRow r : rows) {
            if (r.eventDate() == null) {
                continue;
            }
            if (from != null && r.eventDate().isBefore(from)) {
                continue;
            }
            if (to != null && !r.eventDate().isBefore(to)) {
                continue;
            }
            if (region != null && !region.isBlank() && !region.equals(normalizeRegion(r.region()))) {
                continue;
            }
            if (segment != null && !segment.isBlank() && !segment.equals(r.segment())) {
                continue;
            }
            result.add(r);
        }
        return result;
    }

    /** 自由文本 region → 归一国家/地区名（省市归中国，国名变体归一，未知保留原值） */
    static String normalizeRegion(String raw) {
        if (raw == null || raw.isBlank()) {
            return "未标注";
        }
        String s = raw.trim();
        if (s.contains("欧洲")) {
            return "欧洲";
        }
        for (String hint : CHINA_HINTS) {
            if (s.contains(hint)) {
                return "中国";
            }
        }
        for (Map.Entry<String, String> e : COUNTRY_ALIAS_ORDERED) {
            if (s.contains(e.getKey())) {
                return e.getValue();
            }
        }
        return s;
    }

    private EventRow toEventRow(Map<String, Object> row) {
        return new EventRow(
                (String) row.get("category"),
                (String) row.get("segment"),
                (String) row.get("region"),
                toDouble(row.get("mwh")),
                toDate(row.get("eventDate")),
                (String) row.get("importance"));
    }

    /** 容量换算 GWh 文本（保留 2 位小数） */
    private static String formatGwh(double mwh) {
        return String.format("%.2f", mwh / 1000.0);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static Double toDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : null;
    }

    private static boolean toBool(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        return value instanceof Number n && n.intValue() != 0;
    }

    private LocalDate toDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (value instanceof LocalDate d) {
            return d;
        }
        return LocalDate.parse(String.valueOf(value).substring(0, 10));
    }

    private String toDateString(Object value) {
        LocalDate d = toDate(value);
        return d == null ? null : d.toString();
    }

    /** 时间窗口（days=null 表示全部） */
    private Window resolveWindow(String range) {
        LocalDate to = LocalDate.now();
        String code = range == null ? "90d" : range;
        return switch (code) {
            case "30d" -> new Window("30d", "近30天", to.minusDays(30), to, 30);
            case "365d" -> new Window("365d", "近一年", to.minusDays(365), to, 365);
            case "all" -> new Window("all", "全部", null, to, null);
            default -> new Window("90d", "近90天", to.minusDays(90), to, 90);
        };
    }

    /** 窗口定义 */
    private record Window(String code, String label, LocalDate from, LocalDate to, Integer days) {
    }

    /** 事件行（Mapper 行 → 类型化） */
    private record EventRow(String category, String segment, String region, Double mwh,
                            LocalDate eventDate, String importance) {
    }
}
