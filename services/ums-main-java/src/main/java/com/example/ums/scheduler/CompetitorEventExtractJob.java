package com.example.ums.scheduler;

import com.example.ums.content.service.CompetitorEventExtractionService;
import com.example.ums.content.service.CompetitorEventExtractionService.ExtractionReport;
import com.example.ums.common.alert.AlertService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 竞对事件 AI 自动抽取定时任务（数据获取方案·实施路线第 1 步）。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "competitorEventExtractJob"
 * （建议 cron `0 45 10,15 * * ?`——每日情报批次与综述生成之后各跑一次；
 * 任务超时 ≥5 分钟。抽取按 news_id 幂等，重复调度零 token 成本）。
 *
 * <p>结果语义：整体 skipped（未启用 / LLM 未配置 / 无新闻 / 名单为空）记失败
 * 便于发现配置缺失；正常执行（含 LLM 单包失败）记成功并携带统计。
 */
@Component
@RequiredArgsConstructor
public class CompetitorEventExtractJob {

    private static final Logger log = LoggerFactory.getLogger(CompetitorEventExtractJob.class);

    private final CompetitorEventExtractionService extractionService;
    private final AlertService alertService;

    @XxlJob("competitorEventExtractJob")
    public void execute() {
        try {
            ExtractionReport r = extractionService.extractForLatest(false);
            if (r.skipped()) {
                String msg = "竞对事件抽取跳过：" + String.join("；", r.messages());
                log.warn(msg);
                alertService.alertTaskFailure("competitorEventExtractJob", msg);
                XxlJobHelper.handleFail(msg);
                return;
            }
            StringBuilder msg = new StringBuilder("竞对事件抽取完成：date=" + r.statDate()
                    + " scanned=" + r.newsScanned() + " inserted=" + r.inserted()
                    + " pendingReview=" + r.pending() + " duplicates=" + r.duplicates()
                    + " noCompany=" + r.noCompany() + " failedCalls=" + r.failedCalls());
            for (String m : r.messages()) {
                msg.append("；").append(m);
            }
            XxlJobHelper.handleSuccess(msg.toString());
        } catch (Exception e) {
            log.error("竞对事件抽取任务异常", e);
            alertService.alertTaskFailure("competitorEventExtractJob", "任务异常：" + e.getMessage());
            XxlJobHelper.handleFail("任务异常：" + e.getMessage());
        }
    }
}
