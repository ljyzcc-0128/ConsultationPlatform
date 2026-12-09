package com.example.ums.push.jingcai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 晶彩卡片发送器（底层：钉钉企业内部应用工作通知）。
 *
 * <p>链路：appKey/appSecret 换 accessToken（缓存至过期前 60s）→
 * 工作通知接口发送 action_card 卡片（markdown 正文 + "打开看板"按钮）。
 *
 * <p>前置（见《IAM-晶彩内单点认证集成文档》）：
 * <ul>
 *   <li>应用已在晶彩注册，appKey/appSecret/agentId 由 IAM 负责人提供</li>
 *   <li>本应用服务器出口 IP 已配置到钉钉接口白名单</li>
 *   <li>接收人为钉钉 userid（工号）：登录过的 IAM 用户自动纳入（external_id），
 *       额外名单配置于 UMS_JINGCAI_RECEIVERS，合并去重</li>
 * </ul>
 *
 * <p>发送逻辑收敛在本类；如后续拿到晶彩平台专属卡片 API，
 * 只需替换本类实现，摘要构建与调度触发不用动。
 */
@Component
@EnableConfigurationProperties(JingcaiProperties.class)
@RequiredArgsConstructor
public class JingcaiCardSender {

    private static final Logger log = LoggerFactory.getLogger(JingcaiCardSender.class);

    /** 钉钉新版 accessToken 端点 */
    private static final String TOKEN_URL = "https://api.dingtalk.com/v1.0/oauth2/accessToken";
    /** 钉钉企业内部应用工作通知端点（asyncsend_v2） */
    private static final String SEND_URL = "https://oapi.dingtalk.com/topapi/message/corpconversation/asyncsend_v2";
    /** 钉钉媒体文件上传端点（上传图片换 media_id） */
    private static final String MEDIA_UPLOAD_URL = "https://oapi.dingtalk.com/media/upload";
    /** 钉钉互动卡片创建并投放端点（路线 B：按已发布模板渲染并投放到 IM 机器人单聊） */
    private static final String CARD_DELIVER_URL = "https://api.dingtalk.com/v1.0/card/instances/createAndDeliver";
    /** 卡片实例创建（两步法第一步：绑定 openSpaceId 会话空间） */
    private static final String CARD_CREATE_URL = "https://api.dingtalk.com/v1.0/card/instances";
    /** 卡片实例投放（两步法第二步） */
    private static final String CARD_DELIVER_STEP_URL = "https://api.dingtalk.com/v1.0/card/instances/deliver";
    /** 钉钉 AI 卡片创建并投放端点（免模板：后端直接下发 A2UI 组件树并即时渲染） */
    private static final String AI_CARD_DELIVER_URL = "https://api.dingtalk.com/v1.0/card/ai/instances/createAndDeliver";
    /** 钉钉企业内部应用机器人「人与机器人单聊」批量发送消息端点（会话内直接内联渲染，全客户端版本支持） */
    private static final String ROBOT_OTO_SEND_URL = "https://api.dingtalk.com/v1.0/robot/oToMessages/batchSend";
    /** 钉钉机器人发送互动卡片（普通版）端点：内置模板 StandardCard，cardData 即 JSON Schema */
    private static final String STD_CARD_SEND_URL = "https://api.dingtalk.com/v1.0/im/v1.0/robot/interactiveCards/send";
    /** 普通版互动卡片内置模板 ID（固定值，无需在卡片平台创建模板） */
    private static final String STD_CARD_TEMPLATE_ID = "StandardCard";
    /** 机器人单聊 markdown 消息模板 key（标题 + markdown 正文，支持图片/链接） */
    private static final String ROBOT_MD_MSG_KEY = "sampleMarkdown";
    /** 单次 batchSend 最多接收人数（钉钉限制 20） */
    private static final int ROBOT_BATCH_MAX = 20;
    /** A2UI 公共组件目录（catalog）地址 */
    private static final String A2UI_CATALOG = "https://dingtalk.com/card/a2ui/catalogs/public/catalog.json";
    /** A2UI surface 标识（同一次投放内唯一即可；卡片内容一致故各接收人复用） */
    private static final String A2UI_SURFACE_ID = "jingcai-news";
    /** 条目序号徽标配色（Tag theme 循环取用，对齐设计稿：橙 / 蓝 / 绿） */
    private static final String[] BADGE_THEMES = {"orange", "blue", "green"};
    /** 机器人 markdown 正文的序号徽标（markdown 无彩色能力，用实心数字圆环近似设计稿序号徽标） */
    private static final String[] MD_BADGES = {"❶", "❷", "❸", "❹", "❺"};

    private final JingcaiProperties props;
    private final JingcaiReceiverResolver receiverResolver;
    private final ObjectMapper objectMapper;

    /** token 缓存：过期前 60s 刷新 */
    private String cachedToken;
    private long tokenExpireAtMillis;

    /** 封面图 media_id 缓存：按图片内容 hash，避免当日多组推送重复上传 */
    private final java.util.Map<String, String> mediaIdCache = new java.util.concurrent.ConcurrentHashMap<>();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** 卡片按钮（action_card 多按钮模式：按钮文案 + 跳转链接） */
    public record CardButton(String title, String url) {
    }

    /** AI 卡片单条资讯条目（序号自动生成；url 为空时标题不可点击） */
    public record AiCardItem(String title, String desc, String url) {
    }

    /**
     * 发送供应链日报卡片到配置的接收人（全体名单 + "打开供应链看板"单按钮）。
     *
     * @return 钉钉返回的 task_id（errcode=0 时）
     */
    public long send(String title, String markdown) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getCardLink(), "ums.jingcai.card-link / UMS_JINGCAI_CARD_LINK");
        return send(title, markdown, null, List.of(new CardButton("打开供应链看板", props.getCardLink())));
    }

    /**
     * 发送卡片（部门定向推送）：指定接收人钉钉 userid 列表与自定义按钮组。
     *
     * @param receivers 接收人列表；null 时回退全体名单（JingcaiReceiverResolver.resolve）
     * @param buttons   卡片按钮：单按钮走 single 模式，多按钮走横排 btns 模式（如"资讯中心/分析中心"）
     */
    public long send(String title, String markdown, List<String> receivers, List<CardButton> buttons) {
        return sendActionCard(title, markdown, receivers, buttons);
    }

    /**
     * 发送带封面图的卡片（action_card 路径：供应链日报 / 资讯每日精选回退）。
     *
     * @param banner     封面图 PNG（bannerEnabled 时由调用方渲染；MEDIA_ID 交付时上传换 media_id）
     * @param bannerType 封面类型标识（news / supply），URL 交付方式拼接口参数用
     */
    public long sendDigest(String title, String markdown, List<String> receivers,
            List<CardButton> buttons, byte[] banner, String bannerType) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        String body = coverMarkdown(banner, bannerType) + markdown;
        return sendActionCard(title, body, receivers, buttons);
    }

    /**
     * 互动卡片（路线 B）：为每个接收人单独创建并投放一张卡片到"IM 机器人单聊"场域。
     *
     * <p>卡片内容由钉钉卡片平台已发布的模板（ums.jingcai.card-template-id）渲染：
     * 文本变量走 cardParamMap（键名与模板公有数据变量一一对应），
     * 图片变量走 cardMediaIdParamMap（值为钉钉开放平台 mediaId）。
     * 一个 outTrackId 唯一标识一张卡片，故每个接收人使用独立 outTrackId。
     *
     * @param cardParamMap        卡片变量（键为模板变量名，值为字符串或对象数组；数组直接放在该 Map 内）
     * @param cardMediaIdParamMap 卡片图片变量（键为模板图片变量名，值为 mediaId；图片走 URL 时传空 Map）
     * @param receivers           接收人钉钉 userid 列表
     * @param outTrackIdPrefix    卡片外部唯一标识前缀（实际 outTrackId = 前缀 + 运行时间戳 + userId）
     * @return 成功投放的接收人数量（任一接收人失败即抛错，不做部分静默）
     */
    public int sendInteractiveCard(Map<String, Object> cardParamMap,
            Map<String, String> cardMediaIdParamMap,
            List<String> receivers, String outTrackIdPrefix) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        requireConfigured(props.getCardTemplateId(), "ums.jingcai.card-template-id / UMS_JINGCAI_CARD_TEMPLATE_ID");
        if (receivers == null || receivers.isEmpty()) {
            throw new BadCredentialsException("互动卡片接收人列表为空");
        }
        validateCardVariables(cardParamMap);
        String robotCode = resolveRobotCode();
        String token = accessToken();
        // 每次推送唯一运行标记：outTrackId 追加它，避免同日重复触发命中已存在卡片（param.idempotencyConflict）
        String runTag = Long.toString(System.currentTimeMillis(), 36);
        log.info("互动卡片推送开始: template={} receivers={} newsListSize={} coverImg={}",
                props.getCardTemplateId(), receivers.size(), newsListSize(cardParamMap),
                cardParamMap.get("cover_img"));

        int delivered = 0;
        for (String userId : receivers) {
            Map<String, Object> cardData = new java.util.LinkedHashMap<>();
            if (cardParamMap != null && !cardParamMap.isEmpty()) {
                cardData.put("cardParamMap", toStringParamMap(cardParamMap));
            }
            if (cardMediaIdParamMap != null && !cardMediaIdParamMap.isEmpty()) {
                cardData.put("cardMediaIdParamMap", cardMediaIdParamMap);
            }
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("cardTemplateId", props.getCardTemplateId());
            body.put("outTrackId", truncate(outTrackIdPrefix + runTag + "-" + userId, 64));
            body.put("openSpaceId", "dtv1.card//IM_ROBOT." + userId);
            body.put("imRobotOpenDeliverModel", Map.of("spaceType", "IM_ROBOT", "robotCode", robotCode));
            body.put("cardData", cardData);

            String json;
            try {
                json = objectMapper.writeValueAsString(body);
            } catch (Exception e) {
                throw new BadCredentialsException("互动卡片请求体构建失败: " + e.getMessage());
            }
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(CARD_DELIVER_URL))
                    .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("x-acs-dingtalk-access-token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            JsonNode resp = executeForJsonIdempotent(request, "互动卡片投放");
            if (resp == null) {
                // 同一 outTrackId 当天已创建（param.idempotencyConflict）：视为已投放，跳过重复创建
                delivered++;
                continue;
            }
            // 成功返回 {"processQueryKey":"..."}；失败返回 {"code":..,"message":..}
            if (resp.hasNonNull("code")) {
                String code = resp.path("code").asText();
                String message = resp.path("message").asText("unknown");
                log.error("互动卡片投放失败 userId={} code={} message={}", userId, code, message);
                throw new BadCredentialsException("互动卡片投放失败：" + message + "（code=" + code + "）");
            }
            delivered++;
        }
        log.info("互动卡片投放成功: template={} receivers={}", props.getCardTemplateId(), delivered);
        return delivered;
    }

    /**
     * 互动卡片（群聊场域）：将按已发布模板渲染的一张互动卡片投放到目标群聊。
     *
     * <p>与 {@link #sendInteractiveCard}（IM_ROBOT 逐人单聊投放）同端点，场域改为 IM_GROUP：
     * openSpaceId = dtv1.card//IM_GROUP.{openConversationId}，
     * imGroupOpenDeliverModel 携带 openConversationId + robotCode，一次调用群内全员可见。
     *
     * <p>模板变量键名须与卡片平台模板严格一致（每日精选群推送模板：bannerImg / bannerTitle /
     * bannerSub / dateText / newsCount / newsList / btnNewsText / btnAnalyzeText /
     * urlNewsCenter / urlAnalyzeCenter / footerNote / emptyText）。
     *
     * @param cardParamMap        卡片变量（键为模板变量名；数组/对象值序列化为 JSON 字符串下发）
     * @param cardMediaIdParamMap 卡片图片变量（键为模板图片变量名，值为 mediaId；走 URL 时传空 Map）
     * @param openConversationId  目标群聊 openConversationId
     * @param outTrackId          卡片外部唯一标识（同日重复推送幂等冲突时视为已投放）
     * @return 钉钉返回的 processQueryKey（幂等冲突跳过时返回 "idempotent-skipped"）
     */
    public String sendGroupInteractiveCard(Map<String, Object> cardParamMap,
            Map<String, String> cardMediaIdParamMap, String openConversationId, String outTrackId) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        String templateId = props.getGroupCardTemplateId();
        requireConfigured(templateId, "ums.jingcai.group-card-template-id / UMS_JINGCAI_GROUP_CARD_TEMPLATE_ID");
        requireConfigured(openConversationId, "ums.jingcai.group-open-conversation-id / UMS_JINGCAI_GROUP_OPEN_CONVERSATION_ID");
        if (outTrackId == null || outTrackId.isBlank()) {
            throw new BadCredentialsException("群聊互动卡片 outTrackId 为空");
        }
        if (cardParamMap == null || cardParamMap.isEmpty()) {
            throw new BadCredentialsException("群聊互动卡片变量为空，已终止本次推送");
        }
        validateGroupCardVariables(cardParamMap);
        String robotCode = resolveRobotCode();
        String token = accessToken();
        log.info("群聊互动卡片推送开始: time={} template={} groupId={} newsListSize={} bannerImg={}",
                java.time.LocalDateTime.now(), templateId, openConversationId,
                newsListSize(cardParamMap), cardParamMap.get("bannerImg"));

        Map<String, Object> cardData = new java.util.LinkedHashMap<>();
        cardData.put("cardParamMap", toStringParamMap(cardParamMap));
        if (cardMediaIdParamMap != null && !cardMediaIdParamMap.isEmpty()) {
            cardData.put("cardMediaIdParamMap", cardMediaIdParamMap);
        }
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("cardTemplateId", templateId);
        body.put("outTrackId", truncate(outTrackId, 64));
        body.put("openSpaceId", "dtv1.card//IM_GROUP." + openConversationId);
        Map<String, Object> deliverModel = new java.util.LinkedHashMap<>();
        deliverModel.put("spaceType", "IM_GROUP");
        deliverModel.put("openConversationId", openConversationId);
        deliverModel.put("robotCode", robotCode);
        deliverModel.put("supportForward", true);

        // 两步法：先创建实例并绑定群空间，再投放（createAndDeliver 一步式在部分场域会漏绑
        // spaceId，钉钉返回 "spaceId of card is empty"，见 deliverResults）
        createCardInstance(templateId, truncate(outTrackId, 64),
                "dtv1.card//IM_GROUP." + openConversationId, cardData, token);
        Map<String, Object> deliverBody = new java.util.LinkedHashMap<>();
        deliverBody.put("outTrackId", truncate(outTrackId, 64));
        deliverBody.put("openSpaceId", "dtv1.card//IM_GROUP." + openConversationId);
        deliverBody.put("imGroupOpenDeliverModel", deliverModel);
        deliverCardInstance(deliverBody, token, "群聊互动卡片投放", openConversationId);
        log.info("群聊互动卡片投放成功: template={} groupId={}", templateId, openConversationId);
        return "delivered-" + System.currentTimeMillis();
    }

    /** 两步法第一步：创建卡片实例并绑定 openSpaceId 会话空间。 */
    private void createCardInstance(String templateId, String outTrackId, String openSpaceId,
            Map<String, Object> cardData, String token) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("cardTemplateId", templateId);
        body.put("outTrackId", outTrackId);
        body.put("openSpaceId", openSpaceId);
        // openSpaceId 使用 unionId（IM_ROBOT 场域），必须声明 unionId 模式（默认 1=userId 模式会导致 spaceId is illegal）
        body.put("userIdType", 2);
        body.put("cardData", cardData);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(CARD_CREATE_URL))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .header("x-acs-dingtalk-access-token", token)
                .POST(HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8))
                .build();
        JsonNode resp = executeForJson(request, "创建卡片实例");
        if (resp.hasNonNull("code")) {
            String code = resp.path("code").asText();
            String message = resp.path("message").asText("unknown");
            log.error("创建卡片实例失败 outTrackId={} code={} message={}", outTrackId, code, message);
            throw new BadCredentialsException("创建卡片实例失败：" + message + "（code=" + code + "）");
        }
        log.info("卡片实例创建成功: outTrackId={} openSpaceId={}", outTrackId, openSpaceId);
    }

    /**
     * 两步法第二步：投放卡片实例。校验 HTTP 错误、业务 code 以及 deliverResults
     * 中每一项的 success 标志（外层 success:true 不代表全部投递成功）。
     */
    private void deliverCardInstance(Map<String, Object> body, String token, String scene, String targetDesc) {
        body.put("userIdType", 2);
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new BadCredentialsException(scene + "请求体构建失败: " + e.getMessage());
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(CARD_DELIVER_STEP_URL))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .header("x-acs-dingtalk-access-token", token)
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        JsonNode resp = executeForJson(request, scene);
        log.info("{}投递调试: target={} resp={}", scene, targetDesc, String.valueOf(resp));
        if (resp.hasNonNull("code")) {
            String code = resp.path("code").asText();
            String message = resp.path("message").asText("unknown");
            log.error("{}投递失败 target={} code={} message={}", scene, targetDesc, code, message);
            throw new BadCredentialsException(scene + "投递失败：" + message + "（code=" + code + "）");
        }
        JsonNode results = resp.path("result").path("deliverResults");
        if (!results.isArray() || results.isEmpty()) {
            results = resp.path("deliverResults");
        }
        if (results.isArray()) {
            for (JsonNode item : results) {
                if (!item.path("success").asBoolean(true)) {
                    String spaceType = item.path("spaceType").asText("?");
                    String errorMsg = item.path("errorMsg").asText("unknown");
                    log.error("{}投递失败 target={} spaceType={} errorMsg={}", scene, targetDesc, spaceType, errorMsg);
                    throw new BadCredentialsException(scene + "投递失败：" + errorMsg
                            + "（spaceType=" + spaceType + "）");
                }
            }
        }
    }

    /**
     * 测试模式：同一张卡片平台互动卡片模板改走「机器人与人的单聊」投递，只发给测试接收人，
     * 不进目标群聊。变量组装、必填校验与群聊投放完全一致，真机效果仅场域不同。
     *
     * <p>通道与群聊投放相同端点（{@link #CARD_DELIVER_URL}，card/instances/createAndDeliver），
     * 场域改为 IM_ROBOT：openSpaceId = dtv1.card//IM_ROBOT.{unionId}，
     * imRobotOpenDeliverModel 携带 robotCode + unionId（robot/oToMessages/batchSend 的
     * sampleInteractiveCard msgKey 已被钉钉下线，不支持互动卡片模板）。
     *
     * <p>钉钉 userid 需先换 unionId（topapi/v2/user/get）。outTrackId 含运行时间戳，
     * 每次手动触发都新发一张卡片（测试期预期行为，不做当日幂等）。
     *
     * @param cardParamMap        卡片变量（与群聊投放同一份）
     * @param cardMediaIdParamMap 卡片图片变量（走 URL 时传空 Map）
     * @param testUserIds         测试接收人钉钉 userid 列表
     * @return 成功送达的接收人数量
     */
    public int sendGroupInteractiveCardToTestUsers(Map<String, Object> cardParamMap,
            Map<String, String> cardMediaIdParamMap, List<String> testUserIds) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        String templateId = props.getGroupCardTemplateId();
        requireConfigured(templateId, "ums.jingcai.group-card-template-id / UMS_JINGCAI_GROUP_CARD_TEMPLATE_ID");
        if (testUserIds == null || testUserIds.isEmpty()) {
            throw new BadCredentialsException("测试接收人为空（ums.jingcai.group-test-user-ids / UMS_JINGCAI_GROUP_TEST_USERIDS）");
        }
        if (cardParamMap == null || cardParamMap.isEmpty()) {
            throw new BadCredentialsException("测试互动卡片变量为空，已终止本次推送");
        }
        validateGroupCardVariables(cardParamMap);
        String robotCode = resolveRobotCode();
        String token = accessToken();
        log.info("测试模式互动卡片推送开始: time={} template={} testUsers={} newsListSize={}",
                java.time.LocalDateTime.now(), templateId, testUserIds, newsListSize(cardParamMap));

        Map<String, Object> cardData = new java.util.LinkedHashMap<>();
        cardData.put("cardParamMap", toStringParamMap(cardParamMap));
        if (cardMediaIdParamMap != null && !cardMediaIdParamMap.isEmpty()) {
            cardData.put("cardMediaIdParamMap", cardMediaIdParamMap);
        }
        String runTag = Long.toString(System.currentTimeMillis(), 36);

        int delivered = 0;
        for (String userId : testUserIds) {
            String unionId = resolveUnionId(userId, token);
            String openSpaceId = "dtv1.card//IM_ROBOT." + unionId;
            String outTrackId = truncate("daily-digest-test-" + runTag + "-" + userId, 64);
            Map<String, Object> deliverModel = new java.util.LinkedHashMap<>();
            deliverModel.put("spaceType", "IM_ROBOT");
            deliverModel.put("robotCode", robotCode);
            deliverModel.put("unionId", unionId);

            // 两步法：先创建实例并绑定单聊空间，再投放（createAndDeliver 一步式会返回
            // deliverResults success:false "spaceId of card is empty"）
            createCardInstance(templateId, outTrackId, openSpaceId, cardData, token);
            Map<String, Object> deliverBody = new java.util.LinkedHashMap<>();
            deliverBody.put("outTrackId", outTrackId);
            deliverBody.put("openSpaceId", openSpaceId);
            deliverBody.put("imRobotOpenDeliverModel", deliverModel);
            deliverCardInstance(deliverBody, token, "测试互动卡片(单聊)", "userId=" + userId);
            log.info("测试互动卡片投递成功: userId={} robotCode={} unionId={} outTrackId={}",
                    userId, robotCode, unionId, outTrackId);
            delivered++;
        }
        log.info("测试模式互动卡片推送成功: template={} delivered={}", templateId, delivered);
        return delivered;
    }

    /**
     * 钉钉 userid 换 unionId（oapi/topapi/v2/user/get，需通讯录读权限）。
     * 单聊互动卡片场域（IM_ROBOT）以 unionId 定位接收人。
     */
    private String resolveUnionId(String userid, String token) {
        Map<String, Object> body = map("userid", userid);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://oapi.dingtalk.com/topapi/v2/user/get?access_token=" + token))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8))
                .build();
        JsonNode resp = executeForJson(request, "查询用户 unionId");
        int errcode = resp.path("errcode").asInt(-1);
        if (errcode != 0) {
            String errmsg = resp.path("errmsg").asText("unknown");
            log.error("查询用户 unionId 失败 userid={} errcode={} errmsg={}", userid, errcode, errmsg);
            throw new BadCredentialsException("查询用户 unionId 失败（userid=" + userid
                    + "）：" + errmsg + "（errcode=" + errcode + "）");
        }
        String unionId = resp.path("result").path("unionid").asText("");
        if (unionId.isBlank()) {
            throw new BadCredentialsException("查询用户 unionId 失败：返回 result.unionid 为空（userid=" + userid + "）");
        }
        return unionId;
    }

    /**
     * 群聊互动卡片必填变量校验（每日精选模板口径）：必填项缺失直接抛错终止本次推送并告警，
     * 避免发出残缺卡片。
     *
     * <p>必填：bannerTitle / dateText / urlNewsCenter / urlAnalyzeCenter / newsList。
     * bannerImg 模板已配置兜底占位图，缺失时只告警不终止；其余选填变量缺失由模板隐藏对应组件。
     */
    private void validateGroupCardVariables(Map<String, Object> cardParamMap) {
        for (String key : List.of("bannerTitle", "dateText", "urlNewsCenter", "urlAnalyzeCenter", "newsList")) {
            Object v = cardParamMap.get(key);
            if (v == null || (v instanceof String s && s.isBlank())) {
                log.error("群聊互动卡片必填变量缺失: {}（推送异常告警，终止本次推送）", key);
                throw new BadCredentialsException("群聊互动卡片必填变量缺失：" + key + "，已终止本次推送");
            }
        }
        Object img = cardParamMap.get("bannerImg");
        if (img == null || (img instanceof String s && s.isBlank())) {
            log.warn("群聊互动卡片头图 bannerImg 为空，卡片将使用模板兜底占位图");
        }
    }

    /**
     * cardParamMap 传输要求 Map&lt;String,String&gt;：字符串原样下发，对象/数组等复杂值
     * 序列化为 JSON 字符串（模板内循环变量 news_list 即以此方式下发，供模板解析为列表）。
     */
    private Map<String, String> toStringParamMap(Map<String, Object> cardParamMap) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> e : cardParamMap.entrySet()) {
            Object v = e.getValue();
            if (v == null) {
                continue;
            }
            if (v instanceof String s) {
                out.put(e.getKey(), s);
            } else {
                try {
                    out.put(e.getKey(), objectMapper.writeValueAsString(v));
                } catch (Exception ex) {
                    throw new BadCredentialsException("互动卡片变量序列化失败：" + e.getKey());
                }
            }
        }
        return out;
    }

    /**
     * 互动卡片必填变量校验：必填项缺失直接抛错终止本次推送，避免发出残缺卡片。
     *
     * <p>必填（与卡片平台固定模板变量一致）：card_title / date_text / news_list。
     * cover_img 为头图，模板已配置兜底占位图，缺失时只告警不终止。
     */
    private void validateCardVariables(Map<String, Object> cardParamMap) {
        if (cardParamMap == null || cardParamMap.isEmpty()) {
            throw new BadCredentialsException("互动卡片变量为空，已终止本次推送");
        }
        for (String key : List.of("card_title", "date_text", "news_list")) {
            Object v = cardParamMap.get(key);
            if (v == null || (v instanceof String s && s.isBlank())) {
                throw new BadCredentialsException("互动卡片必填变量缺失：" + key + "，已终止本次推送");
            }
        }
        Object img = cardParamMap.get("cover_img");
        if (img == null || (img instanceof String s && s.isBlank())) {
            log.warn("互动卡片头图 cover_img 为空，卡片将使用模板兜底占位图");
        }
    }

    /** news_list / newsList 条数（仅用于日志） */
    private int newsListSize(Map<String, Object> cardParamMap) {
        Object list = cardParamMap == null ? null
                : cardParamMap.containsKey("newsList") ? cardParamMap.get("newsList") : cardParamMap.get("news_list");
        return list instanceof java.util.Collection<?> c ? c.size() : 0;
    }

    /**
     * 机器人单聊卡片：走企业内部应用机器人「人与机器人单聊」批量发送接口
     * （robot/oToMessages/batchSend）。按按钮数量选择消息模板 Key：
     * <ul>
     *   <li>2 个及以上按钮 → {@code sampleActionCard6}（标题 + markdown 正文 + 横向两个真按钮，
     *       对齐设计稿「资讯中心 / 分析中心」并排按钮）</li>
     *   <li>1 个按钮 → {@code sampleActionCard}（标题 + markdown 正文 + 单个按钮）</li>
     *   <li>无按钮 → {@code sampleMarkdown}（标题 + markdown 正文）</li>
     * </ul>
     * markdown 正文内联渲染封面图与序号资讯条目，无需卡片模板、全客户端版本支持，
     * 可直接看到完整详情并点击按钮跳转，省去二次点击。
     *
     * <p>注意：正文图片走 http(s) URL（由客户端直接拉取）。
     *
     * @param title     卡片标题（会话列表与卡片头部显示）
     * @param items     资讯条目（顺序即序号 1..n）
     * @param bannerUrl 封面图公网 URL（为 null 时不显示封面）
     * @param buttons   底部真实按钮（跳转链接）
     * @param receivers 接收人钉钉 userid 列表
     * @return 成功送达的接收人数量
     */
    public int sendMarkdownCard(String title, List<AiCardItem> items, String bannerUrl,
            List<CardButton> buttons, List<String> receivers) {
        if (items == null || items.isEmpty()) {
            throw new BadCredentialsException("机器人单聊消息条目为空");
        }
        return sendRobotCard(title, buildBodyMarkdown(items, bannerUrl), buttons, receivers);
    }

    /**
     * 机器人单聊卡片（整卡图模式）：正文为一张「整卡渲染图」（头图 + 序号资讯已合成为一张
     * 图片），底部走 action card 原生真按钮（≥2 个时横向双按钮 sampleActionCard6，可点击跳转）。
     *
     * <p>相比 markdown 文本正文，整卡图可还原设计稿的橙 / 蓝 / 绿圆形序号徽标与排版；
     * 代价是图内条目不可逐条点击，故底部保留原生按钮承担跳转。
     *
     * <p>图片走钉钉媒体库 media_id 交付（{@link #uploadMedia}）：正文 ![](media_id) 由钉钉
     * 托管，客户端直接加载，不依赖公网 / 局域网 URL 是否可达，规避封面破图。
     *
     * @param cardImage 整卡图 PNG 字节
     */
    public int sendCardImage(String title, byte[] cardImage, List<CardButton> buttons,
            List<String> receivers) {
        if (cardImage == null || cardImage.length == 0) {
            throw new BadCredentialsException("机器人单聊卡片图片为空");
        }
        return sendRobotCard(title, "![](" + uploadMedia(cardImage) + ")", buttons, receivers);
    }

    /** 机器人单聊卡片发送公共逻辑：校验配置 → 组装 msgKey/msgParam → 按 20 人分批 batchSend */
    private int sendRobotCard(String title, String bodyText, List<CardButton> buttons,
            List<String> receivers) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        if (receivers == null || receivers.isEmpty()) {
            throw new BadCredentialsException("机器人单聊消息接收人列表为空");
        }
        String robotCode = resolveRobotCode();
        String token = accessToken();

        String cardTitle = title == null ? "" : title;
        Map<String, Object> param = map("title", cardTitle, "text", bodyText == null ? "" : bodyText);
        String msgKey;
        if (buttons != null && buttons.size() >= 2) {
            msgKey = "sampleActionCard6";
            // 注意：字段名须为 buttonTitle/buttonUrl（非 actionTitle/actionURL，否则钉钉原样显示 #buttonTitle1# 占位符）
            param.put("buttonTitle1", buttons.get(0).title());
            param.put("buttonUrl1", buttons.get(0).url());
            param.put("buttonTitle2", buttons.get(1).title());
            param.put("buttonUrl2", buttons.get(1).url());
        } else if (buttons != null && buttons.size() == 1) {
            msgKey = "sampleActionCard";
            param.put("singleTitle", buttons.get(0).title());
            param.put("singleURL", buttons.get(0).url());
        } else {
            msgKey = ROBOT_MD_MSG_KEY;
        }
        String msgParam = toJson(param);

        int delivered = 0;
        // batchSend 单次最多 20 人，按批次发放（同一消息内容各批复用）
        for (int from = 0; from < receivers.size(); from += ROBOT_BATCH_MAX) {
            List<String> chunk = receivers.subList(from, Math.min(from + ROBOT_BATCH_MAX, receivers.size()));
            Map<String, Object> body = map(
                    "robotCode", robotCode,
                    "userIds", chunk,
                    "msgKey", msgKey,
                    "msgParam", msgParam);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ROBOT_OTO_SEND_URL))
                    .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("x-acs-dingtalk-access-token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8))
                    .build();

            // 成功返回 {"processQueryKey":"..."}；失败返回 {"code":..,"message":..}
            JsonNode resp = executeForJson(request, "机器人单聊消息");
            if (resp.hasNonNull("code")) {
                String code = resp.path("code").asText();
                String message = resp.path("message").asText("unknown");
                log.error("机器人单聊消息发送失败 code={} message={}", code, message);
                throw new BadCredentialsException("机器人单聊消息发送失败：" + message + "（code=" + code + "）");
            }
            delivered += chunk.size();
        }
        log.info("机器人单聊卡片发送成功: msgKey={} title={} receivers={}", msgKey, cardTitle, delivered);
        return delivered;
    }

    /** 普通版互动卡片底部按钮配色（status）：末位按钮 primary（实心突出），其余 normal（描边） */
    private static final String[] STD_BTN_STATUS = {"normal", "primary", "normal", "normal"};

    /**
     * 机器人单聊「互动卡片（普通版）」：内置模板 {@code StandardCard}，cardData 为 JSON Schema，
     * 正文由数据字段渲染（头图 + 序号资讯数据模块），底部为可自定义配色的真按钮。
     *
     * <p>相比整卡图：正文是结构化数据（标题/摘要/链接逐条渲染，可单独点击），
     * 底部按钮通过 {@code status}（primary 实心 / normal 描边）控制配色、{@code actionType=openLink}
     * 控制跳转，无需在钉钉卡片平台创建或发布模板。
     *
     * @param title       卡片标题（会话列表显示）
     * @param items       资讯条目（顺序即序号 1..n）
     * @param bannerImage 头图 PNG 字节（为空时不显示头图；非空时上传媒体库换 mediaId 交付）
     * @param badgeImages 每条资讯对应的序号徽标 PNG（橙 / 蓝 / 绿圆形，markdown icon 前置图标；
     *                    可为空，为空时不显示徽标）
     * @param buttons     底部按钮（跳转链接）
     * @param receivers   接收人钉钉 userid 列表
     * @return 成功投放的接收人数量（任一接收人失败即抛错，不做部分静默）
     */
    public int sendStandardCard(String title, List<AiCardItem> items, byte[] bannerImage,
            List<byte[]> badgeImages, List<CardButton> buttons, List<String> receivers) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        if (receivers == null || receivers.isEmpty()) {
            throw new BadCredentialsException("互动卡片（普通版）接收人列表为空");
        }
        String robotCode = resolveRobotCode();
        String token = accessToken();

        // 头图走钉钉媒体库 media_id 交付（客户端直连，规避公网/局域网 URL 破图）；4:1 扁横幅
        String bannerMediaId = null;
        if (bannerImage != null && bannerImage.length > 0) {
            bannerMediaId = uploadMedia(bannerImage);
        }
        // 序号徽标（橙/蓝/绿圆形）作为 markdown icon 前置图标，逐条上传换 mediaId
        String[] badgeMediaIds = new String[items.size()];
        if (badgeImages != null) {
            for (int i = 0; i < items.size() && i < badgeImages.size(); i++) {
                byte[] b = badgeImages.get(i);
                if (b != null && b.length > 0) {
                    badgeMediaIds[i] = uploadMedia(b);
                }
            }
        }

        List<Object> contents = new ArrayList<>();
        if (bannerMediaId != null) {
            // 头图：普通版 image 模块只认固定枚举 ratio（4:1 等更扁的值会被忽略并退回默认≈整行宽/高200），
            // 故取最扁的 2:1；画布亦按 2:1 渲染，显示时不被裁切
            contents.add(map("type", "image", "image", bannerMediaId, "ratio", "2:1", "id", "banner"));
        }
        for (int i = 0; i < items.size(); i++) {
            AiCardItem it = items.get(i);
            // 标题加粗并整行可点（链接指向详情页）；摘要 / 来源行用灰色弱化
            StringBuilder md = new StringBuilder();
            String titleText = "**" + escapeMd(it.title()) + "**";
            if (it.url() != null && !it.url().isBlank()) {
                md.append("[").append(titleText).append("](").append(it.url().trim()).append(")");
            } else {
                md.append(titleText);
            }
            if (it.desc() != null && !it.desc().isBlank()) {
                md.append("\n<font color=common_level3_base_color>")
                        .append(escapeMd(it.desc())).append("</font>");
            }
            Map<String, Object> mdBlock = map("type", "markdown", "text", md.toString(),
                    "id", "md_" + (i + 1));
            if (badgeMediaIds[i] != null) {
                mdBlock.put("icon", badgeMediaIds[i]);
            }
            contents.add(mdBlock);
            // 行间分隔线（最后一条之后不加）
            if (i < items.size() - 1) {
                contents.add(map("type", "divider", "id", "div_" + (i + 1)));
            }
        }
        // 底部按钮：action 模块，status 控制配色（primary 实心 / normal 描边），openLink 跳转
        if (buttons != null && !buttons.isEmpty()) {
            List<Object> actions = new ArrayList<>();
            for (int i = 0; i < buttons.size(); i++) {
                CardButton btn = buttons.get(i);
                actions.add(map(
                        "type", "button",
                        "label", map("type", "text", "text", btn.title()),
                        "actionType", "openLink",
                        "url", map("all", btn.url()),
                        "status", STD_BTN_STATUS[i % STD_BTN_STATUS.length],
                        "id", "btn_" + (i + 1)));
            }
            contents.add(map("type", "action", "actions", actions, "id", "action_footer"));
        }

        Map<String, Object> cardData = new java.util.LinkedHashMap<>();
        cardData.put("config", map("autoLayout", true, "enableForward", true));
        cardData.put("contents", contents);
        String cardDataJson = toJson(cardData);
        String runTag = Long.toString(System.currentTimeMillis(), 36);

        int delivered = 0;
        for (String userId : receivers) {
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("cardTemplateId", STD_CARD_TEMPLATE_ID);
            body.put("singleChatReceiver", toJson(map("userId", userId)));
            body.put("cardBizId", truncate("jingcai-std-" + runTag + "-" + userId, 64));
            body.put("robotCode", robotCode);
            body.put("cardData", cardDataJson);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(STD_CARD_SEND_URL))
                    .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("x-acs-dingtalk-access-token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8))
                    .build();

            // 成功返回 {"processQueryKey":"..."}；失败返回 {"code":..,"message":..}
            JsonNode resp = executeForJson(request, "互动卡片(普通版)");
            if (resp.hasNonNull("code")) {
                String code = resp.path("code").asText();
                String message = resp.path("message").asText("unknown");
                log.error("普通版互动卡片发送失败 userId={} code={} message={}", userId, code, message);
                throw new BadCredentialsException("普通版互动卡片发送失败：" + message + "（code=" + code + "）");
            }
            delivered++;
        }
        log.info("普通版互动卡片发送成功: title={} items={} receivers={}", title, items.size(), delivered);
        return delivered;
    }

    /** 拼装 markdown 正文：封面图 + 序号资讯条目（实心序号徽标 + 粗体可点标题 + 摘要引用） */
    private String buildBodyMarkdown(List<AiCardItem> items, String bannerUrl) {
        StringBuilder md = new StringBuilder();
        if (bannerUrl != null && !bannerUrl.isBlank()) {
            md.append("![](").append(bannerUrl.trim()).append(")\n\n");
        }
        for (int i = 0; i < items.size(); i++) {
            AiCardItem it = items.get(i);
            md.append("**").append(MD_BADGES[i % MD_BADGES.length]).append(" ").append(escapeMd(it.title())).append("**");
            if (it.url() != null && !it.url().isBlank()) {
                md.append("　[打开详情](").append(it.url().trim()).append(")");
            }
            md.append("\n\n");
            if (it.desc() != null && !it.desc().isBlank()) {
                md.append("> ").append(it.desc()).append("\n\n");
            }
        }
        return md.toString().trim();
    }

    /** 解析机器人 robotCode：未配置时回退为 appKey（应用 clientId 即 robotCode） */
    private String resolveRobotCode() {
        String code = props.getRobotCode();
        if (code == null || code.isBlank()) {
            code = props.getAppKey();
        }
        requireConfigured(code, "ums.jingcai.robot-code / UMS_JINGCAI_ROBOT_CODE");
        return code;
    }

    private String truncate(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    /**
     * AI 卡片（免模板）：为每个接收人单独创建并投放一张卡片到"IM 机器人单聊"场域。
     *
     * <p>卡片由后端直接下发 A2UI 组件树（封面图 + 标题 + 若干序号条目 + 底部双链接），
     * 无需在钉钉卡片平台配置或发布模板；依赖应用已开通 {@code AICard.Instance.Write} 权限。
     *
     * @param title           卡片标题
     * @param items           资讯条目（顺序即序号 1..n）
     * @param bannerUrl       封面图公网 URL（为 null 时不显示封面）
     * @param buttons         底部链接（用 Markdown 链接承载，点击直接打开 URL）
     * @param receivers       接收人钉钉 userid 列表（内部按 staffId 解释）
     * @param outTrackIdPrefix 卡片外部唯一标识前缀（实际 outTrackId = 前缀 + userId）
     * @return 成功投放的接收人数量（任一接收人失败即抛错，不做部分静默）
     */
    public int sendAiCard(String title, List<AiCardItem> items, String bannerUrl,
            List<CardButton> buttons, List<String> receivers, String outTrackIdPrefix) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        if (receivers == null || receivers.isEmpty()) {
            throw new BadCredentialsException("AI 卡片接收人列表为空");
        }
        String robotCode = resolveRobotCode();
        String token = accessToken();
        // 每次推送唯一运行标记：outTrackId 追加它，避免同日重复触发命中已存在卡片（param.idempotencyConflict）
        String runTag = Long.toString(System.currentTimeMillis(), 36);

        // 卡片内容与接收人无关，A2UI 消息只构建一次
        List<Object> components = new ArrayList<>();
        List<String> rootChildren = new ArrayList<>();
        List<Map<String, Object>> annotations = new ArrayList<>();
        buildAiCardComponents(items, bannerUrl, buttons, components, rootChildren, annotations);
        List<String> a2uiMessages = List.of(
                toJson(map("version", "v1.0", "createSurface",
                        map("surfaceId", A2UI_SURFACE_ID, "catalogId", A2UI_CATALOG))),
                // new-card 投放要求先初始化数据模型（本卡片全为字面量，空对象即可），
                // 缺失该消息会被服务端校验拒绝（HTTP 400 data_model_missing）
                toJson(map("version", "v1.0", "updateDataModel",
                        map("surfaceId", A2UI_SURFACE_ID, "path", "/", "value", Map.of()))),
                toJson(map("version", "v1.0", "updateComponents",
                        map("surfaceId", A2UI_SURFACE_ID, "components", components))));
        String summary = title;

        int delivered = 0;
        for (String userId : receivers) {
            Map<String, Object> body = map(
                    "outTrackId", truncate(outTrackIdPrefix + runTag + "-" + userId, 64),
                    "openSpaceId", "dtv1.card//im_robot." + userId,
                    "protocolVersion", "1.0",
                    // 一次性静态卡片用 FINISH 直接渲染最终内容；PROCESSING 是“生成中/骨架态”，
                    // 本卡片没有后续 update 收尾，用 PROCESSING 客户端会一直显示空白占位
                    "flowStatus", "FINISH",
                    "a2uiMessages", a2uiMessages,
                    "a2uiAnnotations", annotations,
                    "imRobotOpenSpaceModel", map(
                            "supportForward", false,
                            "notification", map("alertContent", summary, "notificationOff", false)),
                    "imRobotOpenDeliverModel", map("robotCode", robotCode),
                    "summary", summary);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(AI_CARD_DELIVER_URL))
                    .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("x-acs-dingtalk-access-token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(toJson(body), StandardCharsets.UTF_8))
                    .build();

            JsonNode resp = executeForJsonIdempotent(request, "AI卡片投放");
            if (resp == null) {
                // 同一 outTrackId 当天已创建（param.idempotencyConflict）：视为已投放，跳过重复创建
                delivered++;
                continue;
            }
            if (!resp.path("success").asBoolean(false)) {
                String code = resp.path("code").asText("unknown");
                String message = resp.path("message").asText("unknown");
                log.error("AI卡片投放失败 userId={} code={} message={}", userId, code, message);
                throw new BadCredentialsException("AI卡片投放失败：" + message + "（code=" + code + "）");
            }
            // 顶层 success=true 不代表每个目标都成功，须逐项检查 deliverResults
            for (JsonNode result : resp.path("result").path("deliverResults")) {
                if (!result.path("success").asBoolean(false)) {
                    String spaceId = result.path("spaceId").asText("");
                    String errorMsg = result.path("errorMsg").asText("unknown");
                    log.error("AI卡片投放部分失败 userId={} spaceId={} errorMsg={}", userId, spaceId, errorMsg);
                    throw new BadCredentialsException("AI卡片投放失败：spaceId=" + spaceId + "，" + errorMsg);
                }
            }
            delivered++;
        }
        log.info("AI卡片投放成功: title={} items={} receivers={}", title, items.size(), delivered);
        return delivered;
    }

    /** 构建 AI 卡片 A2UI 组件树（收集到 components / rootChildren / annotations 三个容器） */
    private void buildAiCardComponents(List<AiCardItem> items, String bannerUrl,
            List<CardButton> buttons, List<Object> components, List<String> rootChildren,
            List<Map<String, Object>> annotations) {
        if (bannerUrl != null && !bannerUrl.isBlank()) {
            // 全宽封面：使用 header 变体（整行宽 × 200），封面按 1.6:1 出图避免被裁剪
            components.add(map("id", "banner", "component", "Image", "url", bannerUrl,
                    "fit", "cover", "variant", "header"));
            rootChildren.add("banner");
        }

        int idx = 1;
        for (AiCardItem item : items) {
            String badgeId = "badge" + idx;
            String bodyId = "body" + idx;
            String titleId = "itemTitle" + idx;
            String descId = "itemDesc" + idx;
            String rowId = "itemRow" + idx;

            // 彩色序号徽标
            components.add(map("id", badgeId, "component", "Tag", "text", String.valueOf(idx),
                    "theme", BADGE_THEMES[(idx - 1) % BADGE_THEMES.length], "variant", "filled"));

            // 标题（有链接时用 Markdown 链接承载点击跳转，渲染器直接打开 URL）
            boolean clickable = item.url() != null && !item.url().isBlank();
            String titleMd = clickable
                    ? "[**" + escapeMd(item.title()) + "**](" + item.url().trim() + ") ›"
                    : "**" + escapeMd(item.title()) + "**";
            components.add(map("id", titleId, "component", "Markdown", "content", titleMd));
            annotations.add(map("surfaceId", A2UI_SURFACE_ID, "componentId", titleId, "type", "artifact"));

            List<String> bodyChildren = new ArrayList<>();
            bodyChildren.add(titleId);
            if (item.desc() != null && !item.desc().isBlank()) {
                components.add(map("id", descId, "component", "Text", "text", item.desc(), "variant", "caption"));
                bodyChildren.add(descId);
            }
            components.add(map("id", bodyId, "component", "Column", "children", bodyChildren, "gap", 4));
            components.add(map("id", rowId, "component", "Row", "align", "center",
                    "children", List.of(badgeId, bodyId), "gap", 8));
            rootChildren.add(rowId);
            idx++;
        }

        // 底部导航：以 Markdown 链接承载（点击直接打开 URL）。
        // 说明：AI 卡片免模板投放接口不接受 Button 的 action.functionCall（openUrl/copyText 等
        // 均被服务端以 param.invalid 拒绝），改用 Markdown 链接——既保证投放 200，又能点击跳转，
        // 与上方条目标题一致。
        if (buttons != null && !buttons.isEmpty()) {
            if (buttons.size() == 1) {
                CardButton btn = buttons.get(0);
                components.add(map("id", "footLink", "component", "Markdown",
                        "content", "[**" + escapeMd(btn.title()) + "**](" + btn.url().trim() + ") ›"));
                rootChildren.add("footLink");
            } else {
                List<String> footChildren = new ArrayList<>();
                int bi = 1;
                for (CardButton btn : buttons) {
                    String linkId = "footLink" + bi;
                    components.add(map("id", linkId, "component", "Markdown",
                            "content", "[**" + escapeMd(btn.title()) + "**](" + btn.url().trim() + ") ›"));
                    footChildren.add(linkId);
                    bi++;
                }
                components.add(map("id", "footRow", "component", "Row", "justify", "spaceBetween",
                        "children", footChildren, "gap", 12));
                rootChildren.add("footRow");
            }
        }

        // 根容器置于数组首位（作为组件树入口）
        components.add(0, map("id", "root", "component", "Column", "children", rootChildren, "gap", 10));
    }

    /**
     * AI 卡片封面图公网 URL：bannerEnabled 且配置了 front-base-url 时返回实时渲染接口地址，否则 null。
     * 钉钉客户端拉图时命中本服务 /api/public/jingcai/banner。
     *
     * @param type news（每日精选，默认）/ supply（供应链日报）
     */
    public String bannerUrl(String type) {
        if (!props.isBannerEnabled()) {
            return null;
        }
        String base = trimTrailingSlash(props.getFrontBaseUrl());
        if (base == null) {
            log.warn("AI 卡片封面图未配置 ums.jingcai.front-base-url，本次跳过封面");
            return null;
        }
        String t = (type == null || type.isBlank()) ? "news" : type;
        return base + "/api/public/jingcai/banner?type=" + t;
    }

    /** 保序、允许 null 值的 Map 构造（替代 Map.of 的 10 键上限与 null 限制） */
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    /** 对象序列化为 JSON 字符串（A2UI 消息要求字符串数组） */
    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BadCredentialsException("AI卡片消息序列化失败: " + e.getMessage());
        }
    }

    /** Markdown 文本转义（仅处理会破坏 [ ]( ) 链接语法的字符） */
    private String escapeMd(String value) {
        return value == null ? "" : value
                .replace("\\", "\\\\")
                .replace("[", "\\[")
                .replace("]", "\\]");
    }

    /** action_card 工作通知发送（markdown 正文 + 单/多按钮） */
    public long sendActionCard(String title, String markdown, List<String> receivers, List<CardButton> buttons) {
        if (!props.isEnabled()) {
            throw new BadCredentialsException("晶彩推送未启用（ums.jingcai.enabled=false）");
        }
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        requireConfigured(props.getAgentId(), "ums.jingcai.agent-id / UMS_JINGCAI_AGENT_ID");
        if (buttons == null || buttons.isEmpty()) {
            throw new BadCredentialsException("卡片按钮不能为空");
        }
        for (CardButton btn : buttons) {
            requireConfigured(btn.url(), "卡片按钮链接（如 ums.jingcai.news-card-link）");
        }

        if (receivers == null) {
            receivers = receiverResolver.resolve();
        }
        if (receivers.isEmpty()) {
            throw new BadCredentialsException(
                    "接收人列表为空：请检查 UMS_JINGCAI_RECEIVERS 配置，或是否有 IAM 用户已登录（auto-subscribe）");
        }

        // action_card 消息体：markdown 正文 + 单按钮（整体跳转 single_title/single_url）
        // 或多按钮（独立跳转 btn_orientation + btn_json_list 横排，元素为 title/action_url）
        String buttonJson;
        if (buttons.size() == 1) {
            CardButton btn = buttons.get(0);
            buttonJson = "\"single_title\":\"" + escape(btn.title())
                    + "\",\"single_url\":\"" + escape(btn.url()) + "\"";
        } else {
            StringBuilder btns = new StringBuilder("[");
            for (int i = 0; i < buttons.size(); i++) {
                CardButton btn = buttons.get(i);
                if (i > 0) {
                    btns.append(',');
                }
                btns.append("{\"title\":\"").append(escape(btn.title()))
                        .append("\",\"action_url\":\"").append(escape(btn.url())).append("\"}");
            }
            btns.append(']');
            buttonJson = "\"btn_orientation\":\"1\",\"btn_json_list\":" + btns;
        }
        String msg = """
                {"msgtype":"action_card","action_card":{
                  "title":"%s","markdown":%s,%s}}
                """.formatted(escape(title), jsonString(markdown), buttonJson);

        String body = "{\"agent_id\":\"" + escape(props.getAgentId())
                + "\",\"userid_list\":\"" + escape(String.join(",", receivers))
                + "\",\"to_all_user\":false,\"msg\":" + msg + "}";

        String token = accessToken();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(SEND_URL + "?access_token=" + token))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        JsonNode resp = executeForJson(request, "工作通知");
        int errcode = resp.path("errcode").asInt(-1);
        if (errcode != 0) {
            String errmsg = resp.path("errmsg").asText("unknown");
            log.error("晶彩卡片发送失败 errcode={} errmsg={}", errcode, errmsg);
            throw new BadCredentialsException("晶彩卡片发送失败：" + errmsg + "（errcode=" + errcode + "）");
        }
        long taskId = resp.path("task_id").asLong();
        log.info("晶彩卡片发送成功: title={} receivers={} task_id={}", title, receivers.size(), taskId);
        return taskId;
    }

    /** 生成封面图 markdown 首行（按 bannerDelivery 交付方式）；未开启或图片为空返回空串 */
    private String coverMarkdown(byte[] banner, String bannerType) {
        if (!props.isBannerEnabled() || banner == null || banner.length == 0) {
            return "";
        }
        String type = (bannerType == null || bannerType.isBlank()) ? "news" : bannerType;
        if ("MEDIA_ID".equalsIgnoreCase(props.getBannerDelivery())) {
            return "![每日精选](" + uploadMedia(banner) + ")\n\n";
        }
        String base = trimTrailingSlash(props.getFrontBaseUrl());
        if (base == null) {
            log.warn("封面图以 URL 交付但未配置 ums.jingcai.front-base-url，本次跳过封面");
            return "";
        }
        return "![每日精选](" + base + "/api/public/jingcai/banner?type=" + type + ")\n\n";
    }

    /** 上传图片到钉钉媒体库，返回 media_id（按内容 hash 缓存，当日多组推送只上传一次） */
    public String uploadMedia(byte[] png) {
        requireConfigured(props.getAppKey(), "ums.jingcai.app-key / UMS_JINGCAI_APP_KEY");
        requireConfigured(props.getAppSecret(), "ums.jingcai.app-secret / UMS_JINGCAI_APP_SECRET");
        String hash = sha256Hex(png);
        String cached = mediaIdCache.get(hash);
        if (cached != null) {
            return cached;
        }
        String boundary = "----UmsJingcai" + System.nanoTime();
        byte[] bodyBytes = buildMultipart(boundary, "media", "banner.png", png);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(MEDIA_UPLOAD_URL + "?access_token=" + accessToken() + "&type=image"))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(bodyBytes))
                .build();

        JsonNode resp = executeForJson(request, "媒体上传");
        int errcode = resp.path("errcode").asInt(-1);
        if (errcode != 0) {
            throw new BadCredentialsException("钉钉媒体上传失败：" + resp.path("errmsg").asText("unknown")
                    + "（errcode=" + errcode + "）");
        }
        String mediaId = resp.path("media_id").asText(null);
        if (mediaId == null || mediaId.isBlank()) {
            throw new BadCredentialsException("钉钉媒体上传未返回 media_id");
        }
        mediaIdCache.put(hash, mediaId);
        return mediaId;
    }

    /** 构造 multipart/form-data 请求体（单文件字段） */
    private byte[] buildMultipart(String boundary, String fieldName, String fileName, byte[] content) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"" + fieldName
                    + "\"; filename=\"" + fileName + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            out.write("Content-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            out.write(content);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new BadCredentialsException("封面图上传请求体构建失败: " + e.getMessage());
        }
        return out.toByteArray();
    }

    private String sha256Hex(byte[] data) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16))
                  .append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(java.util.Arrays.hashCode(data));
        }
    }

    private String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String s = url.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    /** 获取 accessToken（带缓存；失败时报错并清缓存） */
    private synchronized String accessToken() {
        long now = System.currentTimeMillis();
        if (cachedToken != null && now < tokenExpireAtMillis) {
            return cachedToken;
        }
        String body = "{\"appKey\":\"" + escape(props.getAppKey())
                + "\",\"appSecret\":\"" + escape(props.getAppSecret()) + "\"}";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(TOKEN_URL))
                .timeout(Duration.ofSeconds(props.getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        JsonNode resp = executeForJson(request, "accessToken");
        String token = resp.path("accessToken").asText(null);
        if (token == null || token.isBlank()) {
            throw new BadCredentialsException("钉钉 accessToken 获取失败：请核对 appKey/appSecret");
        }
        long expireIn = resp.path("expireIn").asLong(7200);
        cachedToken = token;
        tokenExpireAtMillis = now + (expireIn - 60) * 1000;
        return token;
    }

    private JsonNode executeForJson(HttpRequest request, String endpointName) {
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String body = response.body();
                log.error("钉钉 {} 调用失败 status={} body={}",
                        endpointName, response.statusCode(), body);
                throw new BadCredentialsException("钉钉 " + endpointName + " 调用失败: HTTP "
                        + response.statusCode() + "，响应: " + truncate(body == null ? "" : body, 500));
            }
            return objectMapper.readTree(response.body());
        } catch (BadCredentialsException e) {
            // 401 时 token 可能已失效，清缓存让下次重取
            cachedToken = null;
            throw e;
        } catch (Exception e) {
            cachedToken = null;
            log.error("钉钉 {} 调用异常", endpointName, e);
            throw new BadCredentialsException("钉钉 " + endpointName + " 调用异常: " + e.getMessage());
        }
    }

    /**
     * 执行投放请求；当返回 HTTP 400 且 code=param.idempotencyConflict（同一 outTrackId
     * 当天已创建过）时返回 null，表示“已投放、跳过重复创建”。晶彩卡片 outTrackId 前缀含
     * 当天日期、同日固定，定时任务重试或重复触发再调 createAndDeliver 必冲突；不特殊处理
     * 会把整个任务判失败，进而触发 xxl-job 反复重试形成“一直报错”。
     */
    private JsonNode executeForJsonIdempotent(HttpRequest request, String endpointName) {
        try {
            return executeForJson(request, endpointName);
        } catch (BadCredentialsException e) {
            String msg = e.getMessage();
            if (msg != null && msg.contains("param.idempotencyConflict")) {
                log.warn("钉钉 {} 幂等冲突（outTrackId 当天已创建），视为已投放并跳过", endpointName);
                return null;
            }
            throw e;
        }
    }

    private void requireConfigured(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new BadCredentialsException("晶彩推送配置缺失：" + name);
        }
    }

    /** JSON 字符串值转义（title/url 直接拼接场景） */
    private String escape(String value) {
        return value == null ? "" : value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    /** markdown 正文整体序列化为 JSON 字符串（内容含引号/换行也能安全传输） */
    private String jsonString(String value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BadCredentialsException("卡片正文序列化失败");
        }
    }
}
