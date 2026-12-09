package com.example.ums.push.jingcai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 每日精选群聊互动卡片推送编排（IM_GROUP 场域，与按部门单聊推送互不影响）。
 *
 * <p>链路：取最新采集日 Top3 精选资讯（NewsDigestService.buildItems）→
 * 组装每日精选模板变量（NewsDigestService.buildGroupCardVariables，变量名与卡片平台
 * 每日精选模板严格一致）→ JingcaiCardSender.sendGroupInteractiveCard 一次性投放到目标群聊。
 *
 * <p>测试模式：配置 ums.jingcai.group-test-user-ids（UMS_JINGCAI_GROUP_TEST_USERIDS）时，
 * 同一模板改走机器人单聊投递 sendGroupInteractiveCardToTestUsers，只发给测试人不进群。
 *
 * <p>边界规则：资讯列表为空照常推送（空数组 + emptyText 兜底）；
 * 必填变量（bannerTitle/dateText/urlNewsCenter/urlAnalyzeCenter/newsList）缺失时
 * 直接终止本次推送并告警；异常不静默，向调用方抛出由定时任务/手动接口记录。
 *
 * <p>供 DailyDigestGroupJob（XXL-JOB 定时）与 PushAdminController（手动触发）共用。
 */
@Component
@RequiredArgsConstructor
public class DailyDigestGroupPushService {

    private static final Logger log = LoggerFactory.getLogger(DailyDigestGroupPushService.class);

    /** outTrackId 日期段格式（每日一张，同日重复推送幂等跳过） */
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final NewsDigestService newsDigestService;
    private final JingcaiCardSender cardSender;
    private final JingcaiReceiverResolver receiverResolver;
    private final JingcaiProperties props;

    /** 群推送结果：资讯条数、目标群、模板 ID、钉钉 processQueryKey */
    public record GroupPushReport(int itemCount, String openConversationId, String cardTemplateId,
            String processQueryKey) {
    }

    /**
     * 推送每日精选互动卡片到目标群聊。
     *
     * @return 群推送结果；未启用群推送（UMS_JINGCAI_GROUP_PUSH_ENABLED=false）时返回 null
     */
    public GroupPushReport push() {
        if (!props.isEnabled()) {
            log.warn("群聊每日精选推送：晶彩推送未启用（ums.jingcai.enabled=false），跳过");
            return null;
        }
        if (!props.isGroupPushEnabled()) {
            log.warn("群聊每日精选推送未启用（ums.jingcai.group-push-enabled=false），跳过");
            return null;
        }
        // 测试模式：配置了测试接收人（UMS_JINGCAI_GROUP_TEST_USERIDS，支持登录账号/工号/钉钉userid）
        // 时，同一张卡片模板改走机器人单聊投递（只发给测试人，不进群聊）；置空恢复群聊投放。
        // 接收人经 JingcaiReceiverResolver 从 cp_user 表解析（与日报接收人同源），表内无匹配按字面量处理
        List<String> testUsers = receiverResolver.resolveTestReceivers();

        String groupId = props.getGroupOpenConversationId();
        if (testUsers.isEmpty() && (groupId == null || groupId.isBlank())) {
            log.error("群聊每日精选推送：目标群未配置且未配置测试接收人，终止本次推送并告警");
            throw new IllegalStateException("群聊每日精选推送配置缺失：ums.jingcai.group-open-conversation-id / UMS_JINGCAI_GROUP_OPEN_CONVERSATION_ID");
        }

        List<NewsDigestService.DigestItem> items = newsDigestService.buildItems();
        if (items.isEmpty()) {
            log.warn("群聊每日精选推送：最新采集日无资讯，以空列表推送（emptyText 兜底）");
        }
        String bannerImg = resolveBannerImg();
        if (bannerImg == null || bannerImg.isBlank()) {
            log.warn("群聊每日精选推送：头图未配置（group-banner-image-url 与 front-base-url 均为空），使用模板兜底占位图");
        }
        Map<String, Object> vars = newsDigestService.buildGroupCardVariables(items, bannerImg);

        String target;
        String processQueryKey;
        if (!testUsers.isEmpty()) {
            // 测试模式：机器人单聊批量投递（无 outTrackId 幂等概念，每次调用新发一张）
            String testTrackId = "daily-digest-test-" + LocalDate.now().format(YMD);
            int delivered = cardSender.sendGroupInteractiveCardToTestUsers(vars, Map.of(), testUsers);
            processQueryKey = "test-delivered-" + delivered;
            target = "TEST-USERS:" + String.join(",", testUsers);
            log.info("群聊每日精选测试推送完成: time={} items={} testUsers={} trackId={}",
                    java.time.LocalDateTime.now(), items.size(), testUsers, testTrackId);
        } else {
            String outTrackId = "daily-digest-group-" + LocalDate.now().format(YMD);
            processQueryKey = cardSender.sendGroupInteractiveCard(vars, Map.of(), groupId, outTrackId);
            target = groupId;
            log.info("群聊每日精选推送完成: time={} items={} groupId={} outTrackId={} processQueryKey={}",
                    java.time.LocalDateTime.now(), items.size(), groupId, outTrackId, processQueryKey);
        }
        return new GroupPushReport(items.size(), target, props.getGroupCardTemplateId(), processQueryKey);
    }

    /** 头图公网 https URL：优先独立配置，缺省回退 front-base-url 实时渲染地址（钉钉需公网可达） */
    private String resolveBannerImg() {
        if (props.getGroupBannerImageUrl() != null && !props.getGroupBannerImageUrl().isBlank()) {
            return props.getGroupBannerImageUrl().trim();
        }
        return cardSender.bannerUrl("news");
    }
}
