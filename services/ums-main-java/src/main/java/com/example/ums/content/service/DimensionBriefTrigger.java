package com.example.ums.content.service;

import com.example.ums.content.service.DimensionDailyBriefService.GenerationReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 分析中心维度综述的「事件驱动」触发入口（方案 C：定时任务为主 + 数据变更后异步触发）。
 *
 * <p>所有非定时触发都收敛到这里，统一调用 {@link DimensionDailyBriefService#generateForLatest(boolean)}，
 * 不把「是否生成综述」的判断散落到调用方——该判断集中在 service 内部：
 * 总开关 / LLM 配置 / 库中是否有资讯 / per-dimension SHA-256 digest 缓存 / AtomicBoolean 防重入。
 * 因此重复触发是零成本的（命中缓存即跳过，不消耗 token）。
 *
 * <p>触发原因（仅用于日志归因，不改变生成逻辑）：
 * <ul>
 *   <li>{@code analysis-written}：AI 分析成功落库（cp_news_analysis 写入/更新）——
 *       综述依赖分析结果，此为输入真正就绪的时机，也是最准确的刷新点</li>
 *   <li>{@code batch-ingested}：采集批次入库成功（saved>0）——尽早唤起综述；
 *       若此时异步 AI 分析尚未完成，digest 未变会命中缓存跳过，不浪费 token；
 *       待分析落库后 analysis-written 触发会补一次完整生成</li>
 * </ul>
 *
 * <p>定时触发（XXL-JOB {@code dimensionBriefJob}）直接调用 service 不走这里，
 * 以便在调度日志里返回生成报告；两类触发共享同一 service 与同一防重入锁。
 */
@Component
@RequiredArgsConstructor
public class DimensionBriefTrigger {

    private static final Logger log = LoggerFactory.getLogger(DimensionBriefTrigger.class);

    private final DimensionDailyBriefService briefService;

    /**
     * 异步触发综述刷新（fire-and-forget）。任何异常都吞掉，绝不影响采集/加工主流程。
     */
    @Async("analysisBriefExecutor")
    public void triggerAfterChange(String reason) {
        try {
            GenerationReport r = briefService.generateForLatest(false);
            if (r.skipped()) {
                log.info("[analysis-brief] 触发跳过 reason={}：{}", reason, String.join("；", r.messages()));
            } else {
                log.info("[analysis-brief] 触发完成 reason={} date={} generated={} cached={} failed={}",
                        reason, r.statDate(), r.generated(), r.cached(), r.failed());
            }
        } catch (Exception e) {
            log.warn("[analysis-brief] 触发异常 reason={}: {}", reason, e.getMessage());
        }
    }
}
