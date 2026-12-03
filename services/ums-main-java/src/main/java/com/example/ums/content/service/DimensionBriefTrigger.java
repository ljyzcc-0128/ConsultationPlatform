package com.example.ums.content.service;

import com.example.ums.content.AnalysisBriefProperties;
import com.example.ums.content.service.DimensionDailyBriefService.GenerationReport;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 分析中心维度综述的「事件驱动」触发入口（事件驱动为主 + 定时任务兜底）。
 *
 * <p>所有非定时触发都收敛到这里，统一调用 {@link DimensionDailyBriefService#generateForLatest(boolean)}，
 * 不把「是否生成综述」的判断散落到调用方——该判断集中在 service 内部：
 * 总开关 / LLM 配置 / 库中是否有资讯 / per-dimension SHA-256 digest 缓存 / AtomicBoolean 防重入。
 *
 * <p>触发原因：
 * <ul>
 *   <li>{@code analysis-written}：AI 分析成功落库（cp_news_analysis 写入/更新）——
 *       综述依赖分析结果，此为输入真正就绪的时机，也是唯一的刷新点</li>
 * </ul>
 * 注意：不再监听 {@code batch-ingested}（采集批次入库）——此时异步 AI 分析尚未完成，
 * service 因「无带维度的分析结果」必然空转，不产出任何东西，只会造成日志误导。
 *
 * <p>防抖（trailing debounce）：分析是逐篇落库的，一个采集批次会产生 N 次触发。若每次都立即
 * 生成，digest（按入选 articleId 集合计算）会随集合增长不断变化 → 每次都 cache miss →
 * 重复重算、打 N 次 LLM。这里对触发做 {@code ums.analysis.brief.trigger-debounce-ms} 尾触发合并：
 * 每次触发都重置定时器，静默超过阈值后才真正生成一次（分析批处理跑完后再生成）。
 * 调度器为单线程守护线程，生成任务串行执行，天然避免并发重入被 service 防重入锁丢弃。
 *
 * <p>定时触发（XXL-JOB {@code dimensionBriefJob}）直接调用 service 不走这里，作为最终兜底。
 */
@Component
@RequiredArgsConstructor
public class DimensionBriefTrigger {

    private static final Logger log = LoggerFactory.getLogger(DimensionBriefTrigger.class);

    private final DimensionDailyBriefService briefService;
    private final AnalysisBriefProperties briefProperties;

    /** 单线程守护调度器：生成任务串行化，避免与 service 防重入锁相互丢弃。 */
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "analysis-brief-debounce");
        t.setDaemon(true);
        return t;
    });

    private final Object lock = new Object();
    private ScheduledFuture<?> pending;
    private volatile String pendingReason = "analysis-written";

    /**
     * 触发综述刷新（尾触发防抖合并，fire-and-forget）。任何异常都吞掉，绝不影响采集/加工主流程。
     */
    public void triggerAfterChange(String reason) {
        long delay = Math.max(0L, briefProperties.getTriggerDebounceMs());
        synchronized (lock) {
            pendingReason = reason;
            if (pending != null) {
                pending.cancel(false);
            }
            try {
                pending = scheduler.schedule(this::runOnce, delay, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                log.warn("[analysis-brief] 触发排期失败 reason={}: {}", reason, e.getMessage());
            }
        }
    }

    private void runOnce() {
        String reason = pendingReason;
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

    @PreDestroy
    void shutdown() {
        scheduler.shutdownNow();
    }
}
