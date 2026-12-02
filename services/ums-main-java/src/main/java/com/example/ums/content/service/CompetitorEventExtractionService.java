package com.example.ums.content.service;

import java.time.LocalDate;
import java.util.List;

/**
 * 竞对事件 AI 自动抽取管道（数据获取方案「AI 自动抽取逻辑说明」的代码实现）。
 *
 * <p>七环节对应关系：
 * <ol>
 * <li>触发时机：xxl-job {@code competitorEventExtractJob}（每日批次入库后）+
 *     事件驱动 {@link CompetitorEventTrigger}（analysis-written / batch-ingested）+
 *     管理端手动触发</li>
 * <li>输入：最新发布日全部入库新闻（标题+正文+AI 摘要），竞对名单作 prompt 上下文</li>
 * <li>LLM 结构化抽取：签约/订单/出货/新品/扩产/中标六类事件</li>
 * <li>细分自动归类：容量阈值规则优先（≥5MWh 大储 / 20-300kWh 工商储 / &lt;20kWh 户储），
 *     无容量按 LLM 上下文判断</li>
 * <li>落库与溯源：写 cp_competitor_event 并关联 news_id，is_demo=0</li>
 * <li>质量控制：news_id 幂等 + 标题相似度去重 + 低置信 PENDING 待人工确认</li>
 * <li>前置条件：ums.llm 配置（未配置时 skipped 并给出明确提示）</li>
 * </ol>
 */
public interface CompetitorEventExtractionService {

    /**
     * 对最新发布日的新闻执行竞对事件抽取（幂等：按 news_id 去重，重复触发零 token 成本）。
     *
     * @param force 强制重抽：先删除该发布日已发布的真实事件再整体重跑（用于信源字段/口径变更后回算）
     */
    ExtractionReport extractForLatest(boolean force);

    /**
     * 对指定发布日执行竞对事件抽取（供历史回填：运维/管理端按天补跑）。
     * 幂等策略与 {@link #extractForLatest(boolean)} 一致（按 news_id 去重）。
     *
     * @param date  目标发布日
     * @param force 强制重抽：先删除该发布日已发布的真实事件再整体重跑
     */
    ExtractionReport extractForDate(LocalDate date, boolean force);

    /**
     * 对指定日期区间（含端点）逐日执行竞对事件抽取（供运维/管理端批量历史回填）。
     *
     * <p>内部逐日复用 {@link #extractForDate(LocalDate, boolean)}：每个发布日独立幂等
     * （按 news_id 去重），单日失败不中断整体；区间会按自然日循环，跨度大时注意 token 成本。
     *
     * @param dateFrom 起始发布日（含）
     * @param dateTo   结束发布日（含）
     * @param force    强制重抽：先删除对应发布日已发布的真实事件再整体重跑
     * @return 每个发布日一条抽取报告（按日期升序；dateFrom/dateTo 非法时返回空列表）
     */
    List<ExtractionReport> extractRange(LocalDate dateFrom, LocalDate dateTo, boolean force);

    /**
     * 抽取报告。
     *
     * @param statDate         处理的发布日（skipped 时为 null）
     * @param skipped          是否整体跳过（未启用/LLM 未配置/无新闻/重入）
     * @param newsScanned      本次实际送 LLM 的新闻条数
     * @param inserted         新落库事件数（含 PENDING）
     * @param pending          其中低置信待人工确认条数
     * @param duplicates       标题相似度去重跳过条数
     * @param noCompany        未命中竞对名单丢弃条数
     * @param productsInserted 新落库产品对标条数（同名产品幂等跳过不计）
     * @param failedCalls      LLM 调用失败次数（单包失败不中断整批）
     * @param messages         明细信息
     */
    record ExtractionReport(LocalDate statDate, boolean skipped, int newsScanned,
                            int inserted, int pending, int duplicates,
                            int noCompany, int productsInserted, int failedCalls, List<String> messages) {
    }
}
