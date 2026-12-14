package com.example.ums.scheduler;

import com.example.ums.admin.dto.XxlJobInfo;

import java.util.List;
import java.util.Objects;

/**
 * 分析中心「每日定时爬取方案 v1.0」A~G 层排程清单（单一真源，只读）。
 *
 * <p>背景：方案各层任务（A 事件 / B 容量 / C 政策 / D 产品 / E 标准 / F 指标 / G 历史回填）
 * 的**执行器 handler 均已实现**，本清单只负责把「层 → 落在哪个 XXL-JOB handler → 建议 cron」
 * 固化成代码内单一真源，供运维在 xxl-job-admin 照表建任务，并提供对调度中心实际注册情况的
 * 对照校验（已注册 / 缺失 / cron 口径不符），避免漏建、错配。
 *
 * <p>调度频率由两处决定，本清单只覆盖「整体编排入口」：
 * <ul>
 *   <li>信源层：{@code cp_source.crawl_frequency} + 通用任务 {@code crawlScheduledJob} 每 10 分钟
 *       扫描到期信源（A/B/C 日、D/E 周、F 月，见 V30 迁移）。</li>
 *   <li>编排层：本清单声明的各抽取 / 派生 / 指标任务及其建议执行时点。</li>
 * </ul>
 *
 * <p>本类不改动调度中心数据；实际建任务仍在 xxl-job-admin（或管理后台 xxljob 维护）。
 */
public final class AnalysisCrawlSchedule {

    /** 单条排程项：层 → 执行器 handler → 建议 cron。 */
    public record Entry(String layer, String handler, String cron, String description) {
    }

    /** 待修信源占位：修复后并入的归属任务（不改契约，见方案 §2 注）。 */
    public record PendingSource(String sourceId, String name, String mergeTask, String note) {
    }

    /** 校验结果：声明项在调度中心的注册状态。 */
    public record CheckResult(String layer, String handler, String expectedCron,
                              boolean registered, String actualCron, String status) {

        public static final String OK = "OK";
        public static final String MISSING = "MISSING";
        public static final String CRON_MISMATCH = "CRON_MISMATCH";
    }

    /**
     * A~G 层编排入口清单（建议 cron 取自方案 §3「每日调度编排」）。
     * 每日任务：抓取 06:30 → 事件抽取 07:30 → 事件情报 08:00 → 维度综述 10:30 → 卡片分析 11:00；
     * 月任务：指标抽取每月 1 日 09:00。
     */
    public static final List<Entry> ENTRIES = List.of(
            new Entry("A/B/C/D/E/F 抓取", "crawlScheduledJob", "0 30 6 * * ?",
                    "06:30 起按信源 crawl_frequency 触发到期信源（A/B/C 每日、D/E 每周、F 每月）"),
            new Entry("抽取→r_event", "competitorEventExtractJob", "0 30 7 * * ?",
                    "07:30 资讯→事件结构化抽取 + 门禁校验（容量/类型/区域）落 r_event"),
            new Entry("派生·事件情报", "insightGenerationJob", "0 0 8 * * ?",
                    "08:00 事件级 AI 情报生成（依赖 r_event，逐篇失败隔离）"),
            new Entry("派生·维度综述", "dimensionBriefJob", "0 30 10 * * ?",
                    "10:30 分析中心维度每日综述（事件驱动兜底/补跑）"),
            new Entry("派生·卡片分析", "analysisInsightJob", "0 0 11 * * ?",
                    "11:00 卡片级 AI 分析与预测（市场趋势/预测/KPI 标注/竞对格局）"),
            new Entry("F 指标抽取", "marketMetricExtractJob", "0 0 9 1 * ?",
                    "每月 1 日 09:00 报告/数据集→r_market_metric（装机/价格/预测时序）"));

    /**
     * 待修信源占位（方案 §2 注）：修复后按标注的归属任务并入抓取，不改变契约与清单结构。
     */
    public static final List<PendingSource> PENDING_SOURCES = List.of(
            new PendingSource("INT-02", "待修源 INT-02", "T-E07", "修复后并入侵 T-E07（全球储能事件）抓取"),
            new PendingSource("INT-10", "待修源 INT-10", "T-M01", "修复后并入 F 层 T-M01（IRENA 装机指标）"),
            new PendingSource("INT-12", "待修源 INT-12", "T-M02", "修复后并入 F 层 T-M02（SPE 装机/预测）"),
            new PendingSource("INT-19", "待修源 INT-19", "T-E07", "修复后并入 T-E07（全球储能事件）抓取"),
            new PendingSource("P-20", "待修源 P-20", "T-M02", "修复后并入 F 层 T-M02（SPE 装机/预测）"));

    private AnalysisCrawlSchedule() {
    }

    /**
     * 对照调度中心实际注册的任务，逐条给出注册状态。
     * 按 executorHandler 名称匹配（同 handler 视为已注册）；cron 与建议值不一致记 CRON_MISMATCH。
     *
     * @param declared   声明的排程清单（通常为 {@link #ENTRIES}）
     * @param registered 调度中心返回的任务列表（可为 null 或空）
     */
    public static List<CheckResult> check(List<Entry> declared, List<XxlJobInfo> registered) {
        List<XxlJobInfo> jobs = registered == null ? List.of() : registered;
        return declared.stream().map(entry -> {
            XxlJobInfo job = jobs.stream()
                    .filter(j -> entry.handler().equals(j.getExecutorHandler()))
                    .findFirst()
                    .orElse(null);
            if (job == null) {
                return new CheckResult(entry.layer(), entry.handler(), entry.cron(),
                        false, null, CheckResult.MISSING);
            }
            String actualCron = job.getScheduleConf();
            String status = Objects.equals(normalize(entry.cron()), normalize(actualCron))
                    ? CheckResult.OK : CheckResult.CRON_MISMATCH;
            return new CheckResult(entry.layer(), entry.handler(), entry.cron(),
                    true, actualCron, status);
        }).toList();
    }

    private static String normalize(String cron) {
        return cron == null ? "" : cron.trim();
    }
}
