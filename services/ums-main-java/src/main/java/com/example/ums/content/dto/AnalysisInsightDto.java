package com.example.ums.content.dto;

import com.example.ums.processing.model.CpAnalysisInsight;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 分析中心卡片级 AI 分析与预测 DTO（cp_analysis_insight 读侧）。
 *
 * <p>市场规模与趋势页：analysis=市场趋势研判（market_trend）、forecast=市场规模预测
 * （market_forecast）、kpiAnnotations=KPI 口径标注（market_kpi_annotation）；
 * 行业与竞品页：landscape=竞争格局研判（competitor_landscape）、
 * cardAnnotations=竞对卡口径标注（competitor_card_annotation）。
 *
 * <p>查询侧只读最近一次成功记录（零 LLM 调用）；未生成 / 生成失败时返回 null，
 * 前端回退静态文案（机械洞察 / 口径说明）。
 */
public record AnalysisInsightDto(
        /** 卡片标识 */
        String cardKey,
        /** 卡片标题（一句话结论） */
        String headline,
        /** 核心研判（一句话方向性结论） */
        String judgment,
        /** 分析正文（120-300 字中文） */
        String analysis,
        /** 预测结构（趋势 / 规模预测卡；无则 null） */
        Forecast forecast,
        /** 驱动因素 */
        List<String> drivers,
        /** 风险提示 */
        List<String> risks,
        /** 建议动作 */
        List<String> actions,
        /** 口径标注（KPI / 竞对卡口径说明；无则空列表） */
        List<Annotation> annotations,
        /** 生成模型（溯源） */
        String aiModel,
        /** 生成时间（ISO 字符串） */
        String generatedAt) {

    /** 预测结构 */
    public record Forecast(
            /** 预测视野（如 未来 3 个月 / 未来 2 个季度） */
            String horizon,
            /** 预测条目 */
            List<ForecastItem> items,
            /** 情景假设 */
            List<Scenario> scenarios) {
    }

    /** 预测条目（direction：上行/下行/持平） */
    public record ForecastItem(String metric, String direction, Double point, String unit,
                               List<Double> range, Double confidence, String basis) {
    }

    /** 情景假设 */
    public record Scenario(String name, String desc, String trigger) {
    }

    /** 口径标注（key：KPI / 图表字段键，text：口径说明） */
    public record Annotation(String key, String text) {
    }

    /** 数据行 → DTO（JSON 列反序列化失败按 null / 空处理，不阻断查询） */
    public static AnalysisInsightDto from(CpAnalysisInsight row, ObjectMapper mapper) {
        if (row == null) {
            return null;
        }
        return new AnalysisInsightDto(
                row.getCardKey(),
                row.getHeadline(),
                row.getJudgment(),
                row.getAnalysis(),
                parse(mapper, row.getForecastJson(), new TypeReference<Forecast>() {}),
                parseList(mapper, row.getDriversJson(), new TypeReference<List<String>>() {}),
                parseList(mapper, row.getRisksJson(), new TypeReference<List<String>>() {}),
                parseList(mapper, row.getActionsJson(), new TypeReference<List<String>>() {}),
                parseList(mapper, row.getAnnotationsJson(), new TypeReference<List<Annotation>>() {}),
                row.getAiModel(),
                row.getGeneratedAt() == null ? null : row.getGeneratedAt().toString());
    }

    private static <T> T parse(ObjectMapper mapper, String json, TypeReference<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return mapper.readValue(json, type);
        } catch (Exception e) {
            return null;
        }
    }

    private static <T> List<T> parseList(ObjectMapper mapper, String json, TypeReference<List<T>> type) {
        List<T> parsed = parse(mapper, json, type);
        return parsed != null ? parsed : List.of();
    }
}
