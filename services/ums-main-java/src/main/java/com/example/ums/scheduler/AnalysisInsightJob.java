package com.example.ums.scheduler;

import com.example.ums.content.service.AnalysisInsightService;
import com.example.ums.common.alert.AlertService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 分析中心卡片级 AI 分析与预测定时任务。
 *
 * <p>离线生成市场页（market_trend/market_forecast/market_kpi_annotation）与竞品页
 * （competitor_landscape）卡片：按最新 publish_date 取页面同口径聚合，
 * 输入未变（input_digest 相同）时缓存命中零 token。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "analysisInsightJob"
 * （建议 cron `0 0 11 * * ?`，晚于维度综述，任务超时 ≥5 分钟；可加补跑）。
 *
 * <p>结果语义：整体 skipped（未启用 / LLM 未配置 / 库中无数据 / 重入）记失败便于发现配置缺失；
 * 正常执行（含部分卡片失败）记成功并携带各卡片结果。
 */
@Component
@RequiredArgsConstructor
public class AnalysisInsightJob {

    private static final Logger log = LoggerFactory.getLogger(AnalysisInsightJob.class);

    private final AnalysisInsightService analysisInsightService;
    private final AlertService alertService;

    @XxlJob("analysisInsightJob")
    public void execute() {
        try {
            AnalysisInsightService.GenerationReport report =
                    analysisInsightService.generateForLatest(false);
            if (report.skipped()) {
                String msg = "卡片 AI 分析任务跳过：" + String.join("；", report.messages());
                log.warn(msg);
                alertService.alertTaskFailure("analysisInsightJob", msg);
                XxlJobHelper.handleFail(msg);
                return;
            }
            StringBuilder msg = new StringBuilder("卡片 AI 分析完成：date=" + report.statDate()
                    + " generated=" + report.generated() + " cached=" + report.cached()
                    + " failed=" + report.failed());
            for (String m : report.messages()) {
                msg.append("；").append(m);
            }
            XxlJobHelper.handleSuccess(msg.toString());
        } catch (Exception e) {
            log.error("卡片 AI 分析任务异常", e);
            alertService.alertTaskFailure("analysisInsightJob", "任务异常：" + e.getMessage());
            XxlJobHelper.handleFail("任务异常：" + e.getMessage());
        }
    }
}
