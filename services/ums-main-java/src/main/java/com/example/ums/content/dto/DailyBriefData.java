package com.example.ums.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 完整研判页数据（GET /api/v1/analysis/daily-brief）：
 * 某日全维度 AI 综述（cp_analysis_daily）+ 可回溯日期列表。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DailyBriefData(
        /** 研判统计日（yyyy-MM-dd） */
        String statDate,
        /** 全维度研判行（维度固定顺序） */
        List<Brief> briefs,
        /** 有成功综述的日期（倒序，供回溯切换） */
        List<String> availableDates) {

    /** 单个维度的每日研判 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Brief(
            /** 维度：市场规模与趋势/行业与竞品/项目与机会/政策与合规 */
            String dimension,
            /** 维度导语（AI 生成综述全文） */
            String summary,
            /** 态势判断（方向性结论+依据，分析师式结论） */
            String judgment,
            /** 关键洞察（3-5 条） */
            List<String> keyInsights,
            /** 重点关注项（3-4 条） */
            List<String> focusItems,
            /** 行动建议（3-4 条下一步动作与方向） */
            List<String> actions,
            /** 生成时该维度当日资讯条数（可信度锚点） */
            Integer newsCount,
            /** SUCCESS/FAILED */
            String status,
            /** 失败原因（FAILED 时展示，帮助理解"为什么今天没有研判"） */
            String errorSummary,
            /** 生成模型（溯源） */
            String aiModel,
            /** 最近一次成功生成时间 */
            String generatedAt) {
    }
}
