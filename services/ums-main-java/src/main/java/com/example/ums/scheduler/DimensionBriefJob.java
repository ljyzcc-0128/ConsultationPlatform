package com.example.ums.scheduler;

import com.example.ums.content.service.DimensionDailyBriefService;
import com.example.ums.common.alert.AlertService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 分析中心维度每日 AI 综述定时任务（兜底）。
 *
 * <p>主路径是「AI 分析落库事件驱动」：见 {@code DimensionBriefTrigger}，对分析逐篇落库的
 * 触发做 30s 尾触发防抖合并，分析批处理跑完即生成，无需等到本任务。本任务仅作兜底与补跑，
 * 覆盖事件驱动失效（如直连 DB 导数据不触发）的场景。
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
    private final AlertService alertService;

    @XxlJob("dimensionBriefJob")
    public void execute() {
        try {
            DimensionDailyBriefService.GenerationReport report =
                    dimensionDailyBriefService.generateForLatest(false);
            if (report.skipped()) {
                String msg = "维度综述任务跳过：" + String.join("；", report.messages());
                log.warn(msg);
                alertService.alertTaskFailure("dimensionBriefJob", msg);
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
            alertService.alertTaskFailure("dimensionBriefJob", "任务异常：" + e.getMessage());
            XxlJobHelper.handleFail("任务异常：" + e.getMessage());
        }
    }
}
