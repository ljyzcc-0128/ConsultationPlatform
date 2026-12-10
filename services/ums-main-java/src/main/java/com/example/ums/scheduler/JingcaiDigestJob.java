package com.example.ums.scheduler;

import com.example.ums.push.jingcai.JingcaiDepartmentPushService;
import com.example.ums.push.jingcai.JingcaiProperties;
import com.example.ums.common.alert.AlertService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 晶彩卡片推送定时任务（按部门分组）。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "jingcaiDigestJob"
 * （JobHandler 填 jingcaiDigestJob，建议每个工作日早上调度）。
 *
 * <p>分组推送（见 JingcaiDepartmentPushService）：
 * 供应链 → 供应链看板日报卡片；市场部+产品部 → 资讯每日精选卡片
 * （资讯中心/分析中心双按钮）。空分组自动跳过并在结果中报告。
 * 未启用晶彩推送（UMS_JINGCAI_ENABLED）时任务直接失败并给出原因，便于发现配置缺失。
 */
@Component
@EnableConfigurationProperties(JingcaiProperties.class)
@RequiredArgsConstructor
public class JingcaiDigestJob {

    private static final Logger log = LoggerFactory.getLogger(JingcaiDigestJob.class);

    private final JingcaiDepartmentPushService departmentPushService;
    private final JingcaiProperties jingcaiProperties;
    private final AlertService alertService;

    @XxlJob("jingcaiDigestJob")
    public void execute() {
        if (!jingcaiProperties.isEnabled()) {
            alertService.alertTaskFailure("jingcaiDigestJob", "晶彩推送未启用（UMS_JINGCAI_ENABLED=false）");
            XxlJobHelper.handleFail("晶彩推送未启用（UMS_JINGCAI_ENABLED=false），跳过");
            return;
        }
        try {
            JingcaiDepartmentPushService.DeptPushReport report = departmentPushService.pushByDepartment();
            if (report.taskIds().isEmpty()) {
                String msg = "无分组发起推送：各组接收人为空（或用户部门未补全）、或当日无资讯内容";
                log.warn(msg);
                alertService.alertTaskFailure("jingcaiDigestJob", msg);
                XxlJobHelper.handleFail(msg);
                return;
            }
            StringBuilder msg = new StringBuilder("已按部门推送：");
            report.taskIds().forEach((group, taskId) -> msg.append(group)
                    .append(" → task_id=").append(taskId).append("；"));
            report.groups().forEach((group, ids) ->
                    msg.append(group).append(" ").append(ids.size()).append("人；"));
            XxlJobHelper.handleSuccess(msg.toString());
        } catch (Exception e) {
            log.error("晶彩卡片部门分组推送失败", e);
            alertService.alertTaskFailure("jingcaiDigestJob", "推送失败：" + e.getMessage());
            XxlJobHelper.handleFail("推送失败：" + e.getMessage());
        }
    }
}
