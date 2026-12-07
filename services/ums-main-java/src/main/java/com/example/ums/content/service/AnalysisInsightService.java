package com.example.ums.content.service;

import java.time.LocalDate;
import java.util.List;

/**
 * 分析中心卡片级 AI 分析与预测生成服务（写侧）。
 *
 * <p>离线生成：按最新 publish_date 取页面同口径聚合，逐卡片调用 LLM 生成研判并
 * upsert cp_analysis_insight；输入未变（input_digest 相同）且有 SUCCESS 行时缓存跳过。
 * 查询侧不经过本服务（由 {@link AnalysisInsightReader} 只读），避免循环依赖。
 */
public interface AnalysisInsightService {

    /** 生成全部卡片（XXL-JOB 每日调度 / 管理端触发） */
    GenerationReport generateForLatest(boolean force);

    /** 生成单张卡片（管理端按需触发） */
    GenerationReport generateForCard(String cardKey, boolean force);

    /**
     * 生成结果报告。
     *
     * @param statDate   数据基准日（生成时刻的最新 publish_date；跳过时为 null）
     * @param skipped    是否整体跳过（未启用 / LLM 未配置 / 无资讯）
     * @param generated  新生成或强制重生成的卡片数
     * @param cached     输入未变缓存命中的卡片数（零 token）
     * @param failed     生成失败的卡片数
     * @param messages   逐卡片处理说明
     */
    record GenerationReport(LocalDate statDate, boolean skipped, int generated, int cached,
                            int failed, List<String> messages) {
    }
}
