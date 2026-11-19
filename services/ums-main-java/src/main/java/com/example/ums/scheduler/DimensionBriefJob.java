package com.example.ums.scheduler;

import com.example.ums.content.service.DimensionDailyBriefService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 分析中心维度每日 AI 综述定时任务。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "dimensionBriefJob"
 * （建议 cron `0 30 10 * * ?`，任务超时 ≥5 分钟；可加 15:30 补跑一次——
 * source_digest 未变时缓存命中零 token 成本）。
 *
 * <p>结果语义：整体 skipped（未启用 / LLM 未配置 / 库中无数据 / 重入）记失败
 * 便于发现配置缺失；正常执行（含部分维度失败）记成功并携带各维度结果。
 */
@Component
@RequiredArgsConstructor
public class DimensionBriefJob {

    private static final Logger log = LoggerFactory.getLogger(DimensionBriefJob.class);

    private final DimensionDailyBriefService dimensionDailyBriefService;

    @XxlJob("dimensionBriefJob")
    public void execute() {
        try {
            DimensionDailyBriefService.GenerationReport report =
                    dimensionDailyBriefService.generateForLatest(false);
            if (report.skipped()) {
                String msg = "维度综述任务跳过：" + String.join("；", report.messages());
                log.warn(msg);
                XxlJobHelper.handleFail(msg);
                return;
            }
            StringBuilder msg = new StringBuilder("维度每日综述完成：date=" + report.statDate()
                    + " generated=" + report.generated() + " cached=" + report.cached()
                    + " failed=" + report.failed() + " emptyDimensions=" + report.emptyDimensions());
            for (String m : report.messages()) {
                msg.append("；").append(m);
            }
            XxlJobHelper.handleSuccess(msg.toString());
        } catch (Exception e) {
            log.error("维度每日综述任务异常", e);
            XxlJobHelper.handleFail("任务异常：" + e.getMessage());
        }
    }
}
