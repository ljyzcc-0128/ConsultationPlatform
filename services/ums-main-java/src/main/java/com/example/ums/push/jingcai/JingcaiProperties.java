package com.example.ums.push.jingcai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 晶彩卡片推送配置（底层为钉钉企业内部应用工作通知）。
 *
 * <p>应用信息在晶彩注册（由 IAM 负责人提供 appKey/appSecret/agentId），
 * 服务器出口 IP 需加入钉钉接口白名单（见《IAM-晶彩内单点认证集成文档》）。
 *
 * <p>卡片"打开看板"按钮链接为 IAM SSO 授权地址（在晶彩/钉钉容器内点击自动单点登录），
 * redirect_uri 指向本系统回调并携带 target=/supply-chain 深链参数，登录后直落供应链看板页。
 * app-secret 只走环境变量 UMS_JINGCAI_APP_SECRET，不进代码与仓库。
 */
@ConfigurationProperties(prefix = "ums.jingcai")
public class JingcaiProperties {

    /** 是否启用晶彩卡片推送 */
    private boolean enabled = false;

    /** 晶彩注册应用的钉钉 appKey */
    private String appKey;

    /** 晶彩注册应用的钉钉 appSecret（仅环境变量） */
    private String appSecret;

    /** 钉钉工作通知 agentId */
    private String agentId;

    /** 接收人钉钉 userid 列表（逗号分隔，环境变量配置）；与自动名单合并 */
    private String receivers;

    /** 自动订阅：将已登录（provider=IAM 且 ACTIVE）用户的 external_id 纳入接收名单，默认开启 */
    private boolean autoSubscribe = true;

    /** 日报 AI 综述：LLM 已配置时在日报头部生成数据综述，失败自动降级纯数据版 */
    private boolean aiSummary = true;

    /** 卡片"打开看板"按钮链接（IAM SSO 授权地址，含 URL 编码的 redirect_uri 与 target 参数） */
    private String cardLink;

    /** 资讯每日精选卡片按钮链接（市场部/产品部，IAM SSO 授权地址，target=/news） */
    private String newsCardLink;

    /** 资讯每日精选卡片"分析中心"按钮链接（IAM SSO 授权地址，target=/analysis） */
    private String analysisCardLink;

    /** 卡片形态：ACTION_CARD（工作通知 action_card，默认）/ AI_CARD（AI 卡片，免模板，代码生成）/ INTERACTIVE_CARD（互动卡片，需卡片平台模板） */
    private String cardMode = "ACTION_CARD";

    /**
     * 【测试阶段专用】部门推送固定接收人（逗号分隔钉钉 userid / 工号）。
     * 非空时部门分组结果整体被覆盖：所有分支（供应链 + 市场部/产品部）只推给这些人。
     * 用于测试环境 cp_user 数据不可投递的场景；正式上线置空即可恢复按部门推送。
     */
    private String cardTestUserIds;

    /** 是否渲染封面图（每日精选/日报卡片顶部整幅图） */
    private boolean bannerEnabled = true;

    /** 封面图交付方式：URL（公网接口实时渲染，默认）/ MEDIA_ID（上传钉钉媒体文件） */
    private String bannerDelivery = "URL";

    /** 前端站点基址（拼资讯条目详情链接与封面图 URL，如 http://10.21.13.77） */
    private String frontBaseUrl;

    /** 路线 B 互动卡片模板 ID（钉钉卡片平台创建并发布后提供） */
    private String cardTemplateId;

    /** 互动卡片机器人 robotCode（IM_ROBOT 场域投放必填；留空时回退为 appKey） */
    private String robotCode;

    // --- 群聊每日精选互动卡片推送（IM_GROUP 场域，独立开关） ---

    /** 是否启用群聊每日精选互动卡片推送（定时任务 dailyDigestGroupJob 与手动触发共用该开关） */
    private boolean groupPushEnabled = false;

    /** 目标群聊 openConversationId（群设置 → 群机器人/开放平台获取；UMS_JINGCAI_GROUP_OPEN_CONVERSATION_ID） */
    private String groupOpenConversationId;

    /** 群推送互动卡片模板 ID（不配置时回退 cardTemplateId） */
    private String groupCardTemplateId;

    /** 群卡片头图公网 https URL（钉钉卡片要求公网可访问；不配置时回退 front-base-url 实时渲染地址） */
    private String groupBannerImageUrl;

    /** 群卡片底部备注（为空不下发，模板自动隐藏） */
    private String groupFooterNote;

    /**
     * 测试接收人配置（逗号分隔；UMS_JINGCAI_GROUP_TEST_USERIDS）。每个值支持
     * 登录账号（cp_user.username）/ 工号（cp_user.external_id）/ 钉钉 userid，
     * 由 JingcaiReceiverResolver 统一解析为钉钉 userid。非空时进入测试模式：
     * 同一张卡片模板改走机器人单聊投递（只发给这些人，不进群聊）；置空恢复群聊投放。
     */
    private String groupTestUserIds;

    /** 调用钉钉接口超时秒数 */
    private int timeoutSeconds = 10;

    public List<String> receiverList() {
        if (receivers == null || receivers.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(receivers.split("[,，]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /** 群推送测试接收人列表（逗号分隔，空配置返回空列表） */
    public List<String> groupTestUserIdList() {
        if (groupTestUserIds == null || groupTestUserIds.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(groupTestUserIds.split("[,，]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    // --- getters / setters ---

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getAppKey() { return appKey; }
    public void setAppKey(String appKey) { this.appKey = appKey; }

    public String getAppSecret() { return appSecret; }
    public void setAppSecret(String appSecret) { this.appSecret = appSecret; }

    public String getAgentId() { return agentId; }
    public void setAgentId(String agentId) { this.agentId = agentId; }

    public String getReceivers() { return receivers; }
    public void setReceivers(String receivers) { this.receivers = receivers; }

    public boolean isAutoSubscribe() { return autoSubscribe; }
    public void setAutoSubscribe(boolean autoSubscribe) { this.autoSubscribe = autoSubscribe; }

    public boolean isAiSummary() { return aiSummary; }
    public void setAiSummary(boolean aiSummary) { this.aiSummary = aiSummary; }

    public String getCardLink() { return cardLink; }
    public void setCardLink(String cardLink) { this.cardLink = cardLink; }

    public String getNewsCardLink() { return newsCardLink; }
    public void setNewsCardLink(String newsCardLink) { this.newsCardLink = newsCardLink; }

    public String getAnalysisCardLink() { return analysisCardLink; }
    public void setAnalysisCardLink(String analysisCardLink) { this.analysisCardLink = analysisCardLink; }

    public String getCardMode() { return cardMode; }
    public void setCardMode(String cardMode) { this.cardMode = cardMode; }

    public String getCardTestUserIds() { return cardTestUserIds; }
    public void setCardTestUserIds(String cardTestUserIds) { this.cardTestUserIds = cardTestUserIds; }

    /** 部门推送固定测试接收人列表（逗号分隔，空配置返回空列表） */
    public List<String> cardTestUserIdList() {
        if (cardTestUserIds == null || cardTestUserIds.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(cardTestUserIds.split("[,，]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public boolean isBannerEnabled() { return bannerEnabled; }
    public void setBannerEnabled(boolean bannerEnabled) { this.bannerEnabled = bannerEnabled; }

    public String getBannerDelivery() { return bannerDelivery; }
    public void setBannerDelivery(String bannerDelivery) { this.bannerDelivery = bannerDelivery; }

    public String getFrontBaseUrl() { return frontBaseUrl; }
    public void setFrontBaseUrl(String frontBaseUrl) { this.frontBaseUrl = frontBaseUrl; }

    public String getCardTemplateId() { return cardTemplateId; }
    public void setCardTemplateId(String cardTemplateId) { this.cardTemplateId = cardTemplateId; }

    public String getRobotCode() { return robotCode; }
    public void setRobotCode(String robotCode) { this.robotCode = robotCode; }

    public boolean isGroupPushEnabled() { return groupPushEnabled; }
    public void setGroupPushEnabled(boolean groupPushEnabled) { this.groupPushEnabled = groupPushEnabled; }

    public String getGroupOpenConversationId() { return groupOpenConversationId; }
    public void setGroupOpenConversationId(String groupOpenConversationId) { this.groupOpenConversationId = groupOpenConversationId; }

    /** 群推送模板 ID：未单独配置时回退互动卡片模板 ID */
    public String getGroupCardTemplateId() {
        return groupCardTemplateId == null || groupCardTemplateId.isBlank() ? cardTemplateId : groupCardTemplateId;
    }
    public void setGroupCardTemplateId(String groupCardTemplateId) { this.groupCardTemplateId = groupCardTemplateId; }

    public String getGroupBannerImageUrl() { return groupBannerImageUrl; }
    public void setGroupBannerImageUrl(String groupBannerImageUrl) { this.groupBannerImageUrl = groupBannerImageUrl; }

    public String getGroupFooterNote() { return groupFooterNote; }
    public void setGroupFooterNote(String groupFooterNote) { this.groupFooterNote = groupFooterNote; }

    public String getGroupTestUserIds() { return groupTestUserIds; }
    public void setGroupTestUserIds(String groupTestUserIds) { this.groupTestUserIds = groupTestUserIds; }

    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
}
