package com.example.ums.insight.service;

import com.example.ums.insight.dto.InsightDtos.InsightDetailDto;
import com.example.ums.insight.dto.InsightDtos.InsightPageDto;
import com.example.ums.insight.dto.InsightDtos.InsightStatsDto;

import java.util.List;

/**
 * BESS 行业情报服务（AI 实质性分析，规范 BESS_Industry_Intelligence_IT V1.0）。
 *
 * <p>生成路径：对 cp_news 已采集资讯逐条执行「事实提取 → 核查 → 实质性分析 →
 * BESS 影响 → 发布控制」并落库 cp_industry_insight（管理端手动触发，一期一篇文章
 * 一条情报，news_id 唯一幂等）。
 *
 * <p>查询路径零 LLM 调用：列表/详情/统计只读 DB。
 */
public interface InsightAnalysisService {

    /**
     * 批量生成情报：扫描有正文、尚无情报行的资讯（force=true 时重生成已有情报行的最新资讯）。
     *
     * @param limit  本批上限（1-50）
     * @param force  true=重生成已有情报行
     */
    GenerationReport generateBatch(int limit, boolean force);

    /**
     * 情报列表（分页 + 筛选；自动排除 NO_PUBLISH 归档行与生成失败行）。
     *
     * @param date 事件日期过滤（yyyy-MM-dd；null=不过滤，分析中心默认传当日）
     */
    InsightPageDto list(int page, int size, String importance, String region,
                        String category, String policyStatus, String publishStatus, String q,
                        java.time.LocalDate date);

    /** 情报详情（A–I 模块全量 + 原子事实证据追溯） */
    InsightDetailDto detail(String insightId);

    /** 情报总览统计（分析中心首页聚合 dashboard） */
    InsightStatsDto stats();

    /** 批量生成报告 */
    record GenerationReport(int processed, int generated, int failed, int skipped, List<String> messages) {
    }
}
