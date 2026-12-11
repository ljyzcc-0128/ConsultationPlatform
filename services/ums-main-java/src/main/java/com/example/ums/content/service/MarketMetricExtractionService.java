package com.example.ums.content.service;

import java.time.LocalDate;
import java.util.List;

/**
 * 「报告/数据集→结构化指标」LLM 抽取管道（排期#13，设计 C2 通道）。
 *
 * <p>从 F 层研究/数据集信源（INT-11 IRENA、INT-13 SPE、P-09 S&P、P-10 WoodMac、
 * P-16 Rystad、P-18 PV Tech、INT-18 Baringa、P-15 Infolink、INT-14 Nord Pool）的资讯正文中，
 * 用 LLM 抽取「区域×细分×指标(装机/价格/预测)×期间×值×方向」结构化指标，
 * 落 cp_market_metric，为「市场规模与趋势」页的装机趋势/预测卡提供真实时序基线。
 *
 * <p>幂等：按 news_id 去重（同一资讯只抽取一次，重复触发零 token 成本）；
 * 落库按唯一键 upsert（同身份指标覆盖值与溯源）；
 * 门禁：period + value + metric_code + 可溯源链接齐全才入库（契约 §门禁）。
 */
public interface MarketMetricExtractionService {

    /**
     * 对 F 层信源的最新发布日资讯执行指标抽取（幂等：按 news_id 去重）。
     *
     * @param force 强制重抽：先删除该发布日抽取得到的真实指标（is_demo=0）再整体重跑
     */
    ExtractionReport extractForLatest(boolean force);

    /**
     * 对指定发布日执行指标抽取（供历史回填：运维/管理端按天补跑）。
     *
     * @param date  目标发布日
     * @param force 强制重抽
     */
    ExtractionReport extractForDate(LocalDate date, boolean force);

    /**
     * 对指定日期区间（含端点）逐日执行指标抽取（供运维/管理端批量历史回填，
     * 如 T-H01 历史报告回填）。单日失败不中断整体。
     */
    List<ExtractionReport> extractRange(LocalDate dateFrom, LocalDate dateTo, boolean force);

    /**
     * 抽取报告。
     *
     * @param statDate    处理的发布日（skipped 时为 null）
     * @param skipped     是否整体跳过（未启用/LLM 未配置/无资讯/重入）
     * @param newsScanned 本次实际送 LLM 的资讯条数
     * @param inserted    新落库指标数（按唯一键 upsert 成功计）
     * @param dropped     门禁校验不通过丢弃条数
     * @param failedCalls LLM 调用失败次数（单包失败不中断整批）
     * @param messages    明细信息
     */
    record ExtractionReport(LocalDate statDate, boolean skipped, int newsScanned,
                            int inserted, int dropped, int failedCalls, List<String> messages) {
    }
}
