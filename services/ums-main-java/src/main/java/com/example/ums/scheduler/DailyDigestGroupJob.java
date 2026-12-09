package com.example.ums.scheduler;

import com.example.ums.push.jingcai.DailyDigestGroupPushService;
import com.example.ums.push.jingcai.JingcaiProperties;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

/**
 * 每日精选群聊互动卡片推送定时任务。
 *
 * <p>在 xxl-job 调度中心注册执行器 handler "dailyDigestGroupJob"
 * （JobHandler 填 dailyDigestGroupJob，建议每个工作日早上调度）。
 *
 * <p>推送链路见 DailyDigestGroupPushService：最新采集日 Top3 精选资讯 →
 * 每日精选互动卡片模板（IM_GROUP 场域）一次性投放到目标群聊；
 * 空资讯以 emptyText 兜底照常推送；必填变量缺失或钉钉返回错误时任务失败并告警。
 */
@Component
@EnableConfigurationProperties(JingcaiProperties.class)
@RequiredArgsConstructor
public class DailyDigestGroupJob {

    private static final Logger log = LoggerFactory.getLogger(DailyDigestGroupJob.class);

    private final DailyDigestGroupPushService groupPushService;
    private final JingcaiProperties jingcaiProperties;

    @XxlJob("dailyDigestGroupJob")
    public void execute() {
        if (!jingcaiProperties.isEnabled()) {
            XxlJobHelper.handleFail("晶彩推送未启用（UMS_JINGCAI_ENABLED=false），跳过");
            return;
        }
        if (!jingcaiProperties.isGroupPushEnabled()) {
            XxlJobHelper.handleFail("群聊每日精选推送未启用（UMS_JINGCAI_GROUP_PUSH_ENABLED=false），跳过");
            return;
        }
        try {
            DailyDigestGroupPushService.GroupPushReport report = groupPushService.push();
            if (report == null) {
                XxlJobHelper.handleFail("群聊每日精选推送未发起（开关未开启），跳过");
                return;
            }
            XxlJobHelper.handleSuccess("群聊每日精选推送成功：items=" + report.itemCount()
                    + "，groupId=" + report.openConversationId()
                    + "，template=" + report.cardTemplateId()
                    + "，processQueryKey=" + report.processQueryKey());
        } catch (Exception e) {
            log.error("群聊每日精选互动卡片推送失败（推送异常告警）", e);
            XxlJobHelper.handleFail("群聊每日精选推送失败：" + e.getMessage());
        }
    }
}
