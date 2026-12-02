package com.example.ums.content.service;

import com.example.ums.content.service.CompetitorEventExtractionService.ExtractionReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 竞对事件抽取的「事件驱动」触发入口（与维度综述 DimensionBriefTrigger 同模式）。
 *
 * <p>触发原因（仅用于日志归因）：
 * <ul>
 * <li>{@code analysis-written}：AI 分析落库成功（抽取输入含 AI 摘要，此为输入就绪点）</li>
 * <li>{@code batch-ingested}：采集批次入库成功（尽早唤起，正文已可抽取）</li>
 * </ul>
 *
 * <p>抽取按 news_id 幂等：重复触发零 token 成本；与 xxl-job / 管理端触发共享同一
 * service 防重入锁。任何异常都吞掉，绝不影响采集/加工主流程。
 */
@Component
@RequiredArgsConstructor
public class CompetitorEventTrigger {

    private static final Logger log = LoggerFactory.getLogger(CompetitorEventTrigger.class);

    private final CompetitorEventExtractionService extractionService;

    /** 异步触发竞对事件抽取（fire-and-forget）。 */
    @Async("analysisBriefExecutor")
    public void triggerAfterChange(String reason) {
        try {
            ExtractionReport r = extractionService.extractForLatest(false);
            if (r.skipped()) {
                log.info("[competitor-extract] 触发跳过 reason={}：{}", reason, String.join("；", r.messages()));
            } else {
                log.info("[competitor-extract] 触发完成 reason={} date={} scanned={} inserted={} pending={} dup={}",
                        reason, r.statDate(), r.newsScanned(), r.inserted(), r.pending(), r.duplicates());
            }
        } catch (Exception e) {
            log.warn("[competitor-extract] 触发异常 reason={}: {}", reason, e.getMessage());
        }
    }
}
