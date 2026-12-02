package com.example.ums.content.service.impl;

import com.example.ums.content.dto.CompetitorOverviewDto;
import com.example.ums.content.dto.CompetitorOverviewDto.CompetitorCard;
import com.example.ums.content.dto.CompetitorOverviewDto.EventItem;
import com.example.ums.content.dto.CompetitorOverviewDto.ProductItem;
import com.example.ums.content.dto.CompetitorOverviewDto.ShareItem;
import com.example.ums.content.dto.CompetitorOverviewDto.ShipmentItem;
import com.example.ums.content.service.CompetitorQueryService;
import com.example.ums.processing.mapper.CompetitorMapper;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 竞品页聚合实现：CompetitorMapper 聚合行（Map 别名列）→ 类型化 DTO。
 *
 * <p>「竞争格局概览」份额/出货为信源事件容量聚合：由 AI 抽取管道落库的
 * cp_competitor_event（签约/订单/中标/出货类，is_demo=0）按企业 × 细分 × 区域汇总容量，
 * 不再依赖演示统计表 cp_shipment_stat（已清理）。
 *
 * <p>区域维度按「分层下沉」处理：某细分存在指定区域的事件容量行时按区域聚合，
 * 无区域数据（或未指定区域）时回退该细分全球口径；
 * 竞对卡最新动态要点由事件列表驱动，页面不再有独立动态列表。
 *
 * <p>时间窗口（range=1d/7d/30d/90d）只作用于事件类模块：份额容量聚合、
 * 竞对卡跟踪条数、最新动态均按「近 N 天（截至昨天）」过滤——因信源抓取止步于
 * 前一天，基准日取昨天（1 天=前一天数据）；产品与技术对标读 cp_product_spec
 * 静态规格，不随时间变化。
 */
@Service
@RequiredArgsConstructor
public class CompetitorQueryServiceImpl implements CompetitorQueryService {

    /** 默认统计年度（无事件容量数据时的展示口径） */
    private static final int DEFAULT_YEAR = 2026;
    /** 分细门口径（信源事件容量聚合；无该细分行的细分不返回 markets） */
    private static final List<String> SEGMENTS = List.of("大储", "工商储", "户储");

    private final CompetitorMapper competitorMapper;

    @Override
    public CompetitorOverviewDto overview(String region, String range) {
        // 时间窗口：信源抓取止步于前一天，基准日取昨天（1 天=前一天；7/30/90 天为截至昨天的近 N 天）
        LocalDate dateFrom = LocalDate.now().minusDays(resolveWindowDays(range));

        Integer latestYear = competitorMapper.selectLatestYear();
        int year = latestYear != null ? latestYear : DEFAULT_YEAR;

        // 分细门口径（大储/工商储/户储；无事件容量行时跳过，前端显示"整理中"）
        List<CompetitorOverviewDto.SegmentMarket> markets = new ArrayList<>();
        for (String segment : SEGMENTS) {
            MarketStats stats = buildStats(segment, region, dateFrom);
            if (!stats.shares().isEmpty()) {
                markets.add(new CompetitorOverviewDto.SegmentMarket(segment,
                        stats.totalInstallGwh(), stats.shares(), stats.shipments()));
            }
        }

        // 竞对卡：企业 + 动态聚合（跟踪条数 / P1 数）+ 最新动态标题
        Map<Long, Map<String, Object>> eventAgg = new HashMap<>();
        for (Map<String, Object> row : competitorMapper.selectEventAgg(dateFrom)) {
            eventAgg.put(toLong(row.get("competitorId")), row);
        }
        Map<Long, List<Map<String, Object>>> eventsByCompany = new HashMap<>();
        List<EventItem> events = new ArrayList<>();
        for (Map<String, Object> row : competitorMapper.selectEvents(dateFrom)) {
            events.add(toEventItem(row));
            // 按企业分组（查询按 P1 优先 + 日期倒序，首条即该企业最新重点动态）
            eventsByCompany.computeIfAbsent(toLong(row.get("competitorId")), k -> new ArrayList<>())
                    .add(row);
        }

        List<CompetitorCard> cards = new ArrayList<>();
        for (Map<String, Object> row : competitorMapper.selectCompetitors()) {
            long id = toLong(row.get("id"));
            Map<String, Object> agg = eventAgg.get(id);
            List<Map<String, Object>> companyEvents = eventsByCompany.get(id);
            cards.add(new CompetitorCard(
                    id,
                    (String) row.get("name"),
                    (String) row.get("logoUrl"),
                    parseSegments((String) row.get("segments")),
                    agg != null ? toLong(agg.get("cnt")) : 0L,
                    agg != null ? toLong(agg.get("keyCnt")) : 0L,
                    companyEvents != null && !companyEvents.isEmpty()
                            ? (String) companyEvents.get(0).get("title") : null,
                    companyEvents != null && !companyEvents.isEmpty()
                            ? toDateString(companyEvents.get(0).get("eventDate")) : null));
        }

        List<ProductItem> products = new ArrayList<>();
        for (Map<String, Object> row : competitorMapper.selectProductSpecs()) {
            products.add(new ProductItem(
                    (String) row.get("companyName"),
                    (String) row.get("productName"),
                    (String) row.get("productType"),
                    (String) row.get("segment"),
                    toDouble(row.get("capacityValue")),
                    (String) row.get("capacityUnit"),
                    toDouble(row.get("efficiencyPct")),
                    (String) row.get("techRoute"),
                    (String) row.get("safetyPlan"),
                    (String) row.get("sellingPoint"),
                    (String) row.get("painPoint"),
                    toBool(row.get("isDemo"))));
        }

        return new CompetitorOverviewDto(year, cards, markets, products, events);
    }

    /**
     * 单细分的份额/出货统计：由信源事件容量（签约/订单/中标/出货类，is_demo=0）
     * 按企业聚合得出——share = 企业容量 / 该细分总容量；shipment = 容量折算 GWh。
     *
     * <p>区域下沉：region 非空且该细分下存在该区域的事件容量行时只用这些行，
     * 否则回退该细分全部行（全球口径）。
     */
    private MarketStats buildStats(String segment, String region, LocalDate dateFrom) {
        List<Map<String, Object>> segmentRows = new ArrayList<>();
        for (Map<String, Object> row : competitorMapper.selectEventCapacityBySegment(dateFrom)) {
            if (segment.equals(row.get("segment"))) {
                segmentRows.add(row);
            }
        }
        if (segmentRows.isEmpty()) {
            return new MarketStats(0.0, List.of(), List.of());
        }
        List<Map<String, Object>> scoped = segmentRows;
        if (region != null && !region.isBlank()) {
            List<Map<String, Object>> regionRows = new ArrayList<>();
            for (Map<String, Object> row : segmentRows) {
                if (region.equals(row.get("region"))) {
                    regionRows.add(row);
                }
            }
            if (!regionRows.isEmpty()) {
                scoped = regionRows;
            }
        }

        // 按企业汇总事件容量（MWh）
        Map<String, Double> mwhByCompany = new LinkedHashMap<>();
        for (Map<String, Object> row : scoped) {
            String name = (String) row.get("companyName");
            Double mwh = toDouble(row.get("mwh"));
            if (name == null || mwh == null) {
                continue;
            }
            mwhByCompany.merge(name, mwh, Double::sum);
        }
        double totalMwh = mwhByCompany.values().stream().mapToDouble(Double::doubleValue).sum();

        List<ShareItem> shares = new ArrayList<>();
        List<ShipmentItem> shipments = new ArrayList<>();
        if (totalMwh > 0) {
            mwhByCompany.forEach((name, mwh) -> {
                shares.add(new ShareItem(name, round2(mwh / totalMwh * 100.0), false));
                // 容量折算 GWh 保留 6 位小数：工商储/户储等亚 GWh 量级（如 0.5MWh=0.0005GWh）
                // 若按 2 位舍入会在前端显示为 0.00，丢失真实信息
                shipments.add(new ShipmentItem(name, round6(mwh / 1000.0), null, false));
            });
        }
        return new MarketStats(round6(totalMwh / 1000.0), shares, shipments);
    }

    /** 保留 2 位小数（份额百分比展示口径） */
    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /** 时间窗口枚举 → 天数（1天/7天/30天/90天；为空或未知回退 30 天） */
    private static int resolveWindowDays(String range) {
        if (range == null) {
            return 30;
        }
        return switch (range) {
            case "1d" -> 1;
            case "7d" -> 7;
            case "90d" -> 90;
            default -> 30;
        };
    }

    /** 保留 6 位小数（容量折算 GWh：兼容亚 GWh 量级，前端自适应换算 MWh/GWh 展示） */
    private static double round6(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }

    /** 细分统计中间结构 */
    private record MarketStats(double totalInstallGwh, List<ShareItem> shares,
                               List<ShipmentItem> shipments) {
    }

    private EventItem toEventItem(Map<String, Object> row) {
        return new EventItem(
                toLong(row.get("id")),
                (String) row.get("companyName"),
                (String) row.get("eventType"),
                (String) row.get("eventCategory"),
                (String) row.get("segment"),
                (String) row.get("region"),
                (String) row.get("title"),
                (String) row.get("summary"),
                (String) row.get("importance"),
                toDateString(row.get("eventDate")),
                toBool(row.get("isDemo")),
                (String) row.get("newsId"));
    }

    /** segments JSON 字符串数组解析（失败回退空列表，演示数据允许手工维护） */
    private List<String> parseSegments(String segments) {
        List<String> result = new ArrayList<>();
        if (segments != null && !segments.isBlank()) {
            for (String part : segments.replace("[", "").replace("]", "")
                    .replace("\"", "").split(",")) {
                if (!part.isBlank()) {
                    result.add(part.trim());
                }
            }
        }
        return result;
    }

    private String toDateString(Object value) {
        return value == null ? null : String.valueOf(value).substring(0, 10);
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
