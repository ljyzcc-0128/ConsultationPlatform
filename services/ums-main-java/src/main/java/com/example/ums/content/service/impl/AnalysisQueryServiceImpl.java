package com.example.ums.content.service.impl;

import com.example.ums.content.dto.AnalysisOverviewDto;
import com.example.ums.content.dto.DimensionDetailDto;
import com.example.ums.content.dto.TopNewsDto;
import com.example.ums.content.dto.TrendPointDto;
import com.example.ums.content.service.AnalysisQueryService;
import com.example.ums.content.service.DimensionDailyBriefService;
import com.example.ums.processing.mapper.NewsAnalysisMapper;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分析中心统计实现：NewsAnalysisMapper 聚合行（Map 别名列）→ 类型化 DTO。
 *
 * <p>维度标签与 AI 加工写入值一致（NewsDetailDto.AnalysisDto 注释同为该四值契约）。
 */
@Service
@RequiredArgsConstructor
public class AnalysisQueryServiceImpl implements AnalysisQueryService {

    /** 合法维度标签（与 AI v2 写库值 / 前端资讯中心筛选常量一致） */
    private static final List<String> DIMENSIONS = List.of(
            "政策与合规", "市场规模与趋势", "行业与竞品", "项目与机会");

    private static final int TREND_MONTHS = 12;
    private static final int OVERVIEW_TOP_N = 5;
    private static final int DIMENSION_TOP_N = 10;

    private final NewsAnalysisMapper newsAnalysisMapper;
    private final DimensionDailyBriefService dimensionDailyBriefService;

    @Override
    public AnalysisOverviewDto overview() {
        Map<String, Object> agg = newsAnalysisMapper.selectOverviewAgg();
        LocalDate latest = toLocalDate(agg.get("latestDate"));
        return new AnalysisOverviewDto(
                toLong(agg.get("total")),
                toDouble(agg.get("avgScore")),
                toLong(agg.get("highImpact")),
                latest,
                toCountMap(newsAnalysisMapper.selectDimensionCounts()),
                toCountMap(newsAnalysisMapper.selectRegionCounts(null)),
                toTrend(newsAnalysisMapper.selectMonthlyTrend(trendSince(), null)),
                toTopNews(newsAnalysisMapper.selectTopNews(null, OVERVIEW_TOP_N)));
    }

    @Override
    public DimensionDetailDto dimensionDetail(String dimension) {
        if (dimension == null || !DIMENSIONS.contains(dimension)) {
            throw new IllegalArgumentException(
                    "非法分析维度：" + dimension + "（合法值：" + String.join("/", DIMENSIONS) + "）");
        }
        Map<String, Object> agg = newsAnalysisMapper.selectDimensionAgg(dimension);
        return new DimensionDetailDto(
                dimension,
                toLong(agg.get("total")),
                toLong(agg.get("highImpact")),
                toLong(agg.get("regionCount")),
                toDouble(agg.get("avgScore")),
                toCountMap(newsAnalysisMapper.selectRegionCounts(dimension)),
                toTrend(newsAnalysisMapper.selectMonthlyTrend(trendSince(), dimension)),
                toTopNews(newsAnalysisMapper.selectTopNews(dimension, DIMENSION_TOP_N)),
                // 最新发布日 AI 综述（只读 DB；未生成/失败时为 null，前端回退静态文案）
                dimensionDailyBriefService.getBrief(dimension));
    }

    private LocalDate trendSince() {
        return LocalDate.now().minusMonths(TREND_MONTHS);
    }

    private Map<String, Long> toCountMap(List<Map<String, Object>> rows) {
        Map<String, Long> result = new LinkedHashMap<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                String label = (String) row.get("label");
                if (label != null && !label.isBlank()) {
                    result.put(label, toLong(row.get("cnt")));
                }
            }
        }
        return result;
    }

    private List<TrendPointDto> toTrend(List<Map<String, Object>> rows) {
        List<TrendPointDto> result = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                result.add(new TrendPointDto((String) row.get("month"),
                        (String) row.get("dimension"), toLong(row.get("cnt"))));
            }
        }
        return result;
    }

    private List<TopNewsDto> toTopNews(List<Map<String, Object>> rows) {
        List<TopNewsDto> result = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                result.add(new TopNewsDto(
                        (String) row.get("articleId"),
                        (String) row.get("title"),
                        (String) row.get("summary"),
                        (String) row.get("sourceName"),
                        toLocalDate(row.get("publishDate")),
                        (String) row.get("region"),
                        toInteger(row.get("importanceScore"))));
            }
        }
        return result;
    }

    private long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private double toDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    private Integer toInteger(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    private LocalDate toLocalDate(Object value) {
        return value instanceof LocalDate d ? d : null;
    }
}
