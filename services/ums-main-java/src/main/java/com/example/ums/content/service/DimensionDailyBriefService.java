package com.example.ums.content.service;

import com.example.ums.content.dto.DailyBriefDto;

import java.time.LocalDate;
import java.util.List;

/**
 * 分析中心维度每日 AI 综述。
 *
 * <p>生成：基于最新发布日（latest publish_date）当日新闻（含 cp_news_analysis
 * AI 字段）按维度调用 LLM 生成综述，持久化到 cp_analysis_daily；
 * 查询：只读 DB，绝不触发 LLM。
 */
public interface DimensionDailyBriefService {

    /**
     * 查询某维度当日 AI 综述。
     * 未生成 / 生成失败 / 当日该维度无新闻 / LLM 未配置时返回 null（前端回退静态文案）。
     */
    DailyBriefDto getBrief(String dimension);

    /**
     * 为最新发布日的四个维度生成/刷新综述。
     * force=true 时无视 source_digest 缓存强制重生成（管理端补跑用）。
     */
    GenerationReport generateForLatest(boolean force);

    /** 生成结果报告（XXL-JOB 与管理端接口共用出参） */
    record GenerationReport(
            /** 统计日（生成时刻的最新 publish_date） */
            LocalDate statDate,
            /** 是否整体跳过（未启用 / LLM 未配置 / 库中无资讯 / 已有任务进行中） */
            boolean skipped,
            /** 本次新生成条数 */
            int generated,
            /** 缓存命中跳过条数（digest 相同且非 force） */
            int cached,
            /** 失败条数 */
            int failed,
            /** 当日无新闻的维度数 */
            int emptyDimensions,
            /** 附加说明（跳过原因 / 各维度结果） */
            List<String> messages) {
    }
}
