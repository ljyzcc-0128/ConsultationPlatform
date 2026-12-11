package com.example.ums.scheduler;

import com.example.ums.common.alert.AlertService;
import com.example.ums.content.service.MarketMetricExtractionService;
import com.example.ums.content.service.MarketMetricExtractionService.ExtractionReport;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 「报告/数据集→结构化指标」AI 抽取定时任务（排期#13，设计 §C2 通道）。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "marketMetricExtractJob"
 * （建议每月 1 次——F 层研究/数据集源多为月度更新；任务超时 ≥5 分钟。
 * 抽取按 news_id 幂等，重复调度零 token 成本）。
 *
 * <p>结果语义：整体 skipped（未启用 / LLM 未配置 / 无资讯）记失败便于发现配置缺失；
 * 正常执行（含 LLM 单包失败）记成功并携带统计。
 */
@Component
@RequiredArgsConstructor
public class MarketMetricExtractJob {

    private static final Logger log = LoggerFactory.getLogger(MarketMetricExtractJob.class);

    private final MarketMetricExtractionService extractionService;
    private final AlertService alertService;

    @XxlJob("marketMetricExtractJob")
    public void execute() {
        try {
            ExtractionReport r = extractionService.extractForLatest(false);
            if (r.skipped()) {
                String msg = "市场指标抽取跳过：" + String.join("；", r.messages());
                log.warn(msg);
                alertService.alertTaskFailure("marketMetricExtractJob", msg);
                XxlJobHelper.handleFail(msg);
                return;
            }
            StringBuilder msg = new StringBuilder("市场指标抽取完成：date=" + r.statDate()
                    + " scanned=" + r.newsScanned() + " inserted=" + r.inserted()
                    + " dropped=" + r.dropped() + " failedCalls=" + r.failedCalls());
            for (String m : r.messages()) {
                msg.append("；").append(m);
            }
            XxlJobHelper.handleSuccess(msg.toString());
        } catch (Exception e) {
            log.error("市场指标抽取任务异常", e);
            alertService.alertTaskFailure("marketMetricExtractJob", "任务异常：" + e.getMessage());
            XxlJobHelper.handleFail("任务异常：" + e.getMessage());
        }
    }
}
