package com.example.ums.ai.async;

import com.example.ums.ai.service.AiEnrichService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * AI 加工异步执行器（替代原 content.parsed MQ 消费者）。
 *
 * 独立 Bean 承载 @Async（避免同类自调用代理失效）：入库成功后调用，AI 故障
 * 不阻断采集链路（AI-004 口径不变，失败记 ai_processing_log，可经补加工接口回填）。
 */
@Component("aiEnrichExecutorWorker")
@RequiredArgsConstructor
public class AiEnrichExecutor {

    private static final Logger log = LoggerFactory.getLogger(AiEnrichExecutor.class);

    private final AiEnrichService aiEnrichService;

    @Async("aiEnrichExecutor")
    public void enrichAsync(String articleId) {
        try {
            aiEnrichService.enrich(articleId);
        } catch (Exception e) {
            // 原语义：摘要失败重试 3 次 → DLQ；进程内异步改为记录日志，
            // 由 /internal/ai/reprocess、管理后台补加工接口回填
            log.warn("[ai] 异步加工失败 articleId={}: {}", articleId, e.getMessage());
        }
    }
}
