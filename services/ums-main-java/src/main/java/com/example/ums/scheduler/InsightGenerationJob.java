package com.example.ums.scheduler;

import com.example.ums.insight.service.InsightAnalysisService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 事件情报每日生成定时任务（BESS 情报规范 A–I 模块）。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "insightGenerationJob"
 * （建议排在抓取任务之后，如 cron `0 30 11 * * ?`；任务超时 ≥30 分钟，
 * 每篇一次 LLM 结构化调用，逐篇失败隔离，单篇失败不影响整批）。
 *
 * <p>参数（xxl-job 任务参数，JSON 或空）：{"limit":30}，缺省每批 30 篇。
 * 幂等：news_id 唯一，默认只处理尚无情报行的资讯；重生成走管理端
 * POST /api/v1/admin/insights/generate?force=true。
 */
@Component
@RequiredArgsConstructor
public class InsightGenerationJob {

    private static final Logger log = LoggerFactory.getLogger(InsightGenerationJob.class);

    private static final int DEFAULT_LIMIT = 30;

    private final InsightAnalysisService insightAnalysisService;

    @XxlJob("insightGenerationJob")
    public void execute() {
        try {
            int limit = parseLimit(XxlJobHelper.getJobParam());
            InsightAnalysisService.GenerationReport report =
                    insightAnalysisService.generateBatch(limit, false);
            if (report.processed() == 0) {
                String msg = "情报生成任务跳过：" + String.join("；", report.messages());
                log.warn(msg);
                XxlJobHelper.handleFail(msg);
                return;
            }
            StringBuilder msg = new StringBuilder("事件情报生成完成：候选 " + report.processed()
                    + " 成功 " + report.generated() + " 失败 " + report.failed()
                    + " 跳过(无正文) " + report.skipped());
            for (String m : report.messages()) {
                msg.append("；").append(m);
            }
            if (report.failed() > 0) {
                XxlJobHelper.handleSuccess(msg.toString());
                log.warn(msg.toString());
            } else {
                XxlJobHelper.handleSuccess(msg.toString());
                log.info(msg.toString());
            }
        } catch (Exception e) {
            log.error("情报生成任务异常", e);
            XxlJobHelper.handleFail("任务异常：" + e.getMessage());
        }
    }

    /** 解析任务参数 {"limit":30} 或纯数字；非法或缺省用默认值 */
    private int parseLimit(String param) {
        if (param == null || param.isBlank()) {
            return DEFAULT_LIMIT;
        }
        try {
            String p = param.trim();
            if (p.startsWith("{")) {
                com.fasterxml.jackson.databind.JsonNode node =
                        new com.fasterxml.jackson.databind.ObjectMapper().readTree(p);
                return node.path("limit").asInt(DEFAULT_LIMIT);
            }
            return Integer.parseInt(p);
        } catch (Exception e) {
            log.warn("情报生成任务参数解析失败，使用默认 limit={}，原始参数：{}", DEFAULT_LIMIT, param);
            return DEFAULT_LIMIT;
        }
    }
}
