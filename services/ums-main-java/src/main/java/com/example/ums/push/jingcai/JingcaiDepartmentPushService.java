package com.example.ums.push.jingcai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 晶彩卡片按部门分组推送编排。
 *
 * <p>分组依据登录时落库的 department_name（IAM ORG_NAME / ORG_NAME_PATH）：
 * <ul>
 *   <li>供应链 → 供应链看板日报卡片（"打开供应链看板"单按钮，card-link）</li>
 *   <li>市场部 + 产品部 → 资讯每日精选卡片（"资讯中心 / 分析中心"双按钮，
 *       news-card-link / analysis-card-link），同卡片内容合并接收人一次发送</li>
 * </ul>
 *
 * <p>空分组（无人或部门未补全）自动跳过；资讯无当日内容时市场部/产品部跳过。
 * 供 PushAdminController（手动触发）与 JingcaiDigestJob（定时）共用。
 */
@Component
@RequiredArgsConstructor
public class JingcaiDepartmentPushService {

    private static final Logger log = LoggerFactory.getLogger(JingcaiDepartmentPushService.class);

    /** outTrackId 日期段格式（每日一张，同日重复推送会覆盖同一张卡片） */
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final SupplyChainDigestService supplyChainDigestService;
    private final NewsDigestService newsDigestService;
    private final JingcaiCardSender cardSender;
    private final JingcaiReceiverResolver receiverResolver;
    private final JingcaiProperties props;

    /** 推送结果：各分组接收人名单 + 实际发起推送的组 → 钉钉 task_id */
    public record DeptPushReport(Map<String, List<String>> groups, Map<String, Long> taskIds) {
    }

    /**
     * 按部门分组推送晶彩卡片。
     *
     * @return 分组名单与各组钉钉 task_id；某组未推送时 taskIds 中无该组（groups 仍保留名单便于排查）
     */
    public DeptPushReport pushByDepartment() {
        Map<String, List<String>> groups = receiverResolver.resolveGroupedByDepartment();
        Map<String, Long> taskIds = new LinkedHashMap<>();

        // 供应链 → 供应链看板日报（单按钮）
        List<String> supplyChainReceivers = groups.get(JingcaiReceiverResolver.DEPT_SUPPLY_CHAIN);
        if (supplyChainReceivers != null && !supplyChainReceivers.isEmpty()) {
            SupplyChainDigestService.DigestCard card = supplyChainDigestService.build();
            taskIds.put(JingcaiReceiverResolver.DEPT_SUPPLY_CHAIN,
                    cardSender.sendDigest(card.title(), card.markdown(), supplyChainReceivers,
                            List.of(new JingcaiCardSender.CardButton("打开供应链看板", props.getCardLink())),
                            card.banner(), "supply"));
        } else {
            log.info("供应链分组无接收人，跳过供应链日报推送");
        }

        // 市场部 + 产品部 → 资讯每日精选（双按钮，合并接收人）
        List<String> newsReceivers = new ArrayList<>(
                groups.getOrDefault(JingcaiReceiverResolver.DEPT_MARKETING, List.of()));
        for (String id : groups.getOrDefault(JingcaiReceiverResolver.DEPT_PRODUCT, List.of())) {
            if (!newsReceivers.contains(id)) {
                newsReceivers.add(id);
            }
        }
        if (!newsReceivers.isEmpty()) {
            String groupKey = JingcaiReceiverResolver.DEPT_MARKETING + "+" + JingcaiReceiverResolver.DEPT_PRODUCT;
            List<NewsDigestService.DigestItem> items = newsDigestService.buildItems();
            if (items.isEmpty()) {
                log.warn("资讯每日精选无当日内容，跳过市场部/产品部推送");
            } else if ("AI_CARD".equalsIgnoreCase(props.getCardMode())) {
                // 免模板路径：后端直接下发 A2UI 组件树（封面 + 序号条目 + 底部双链接），逐接收人投放到 IM 机器人单聊
                List<JingcaiCardSender.AiCardItem> aiItems = items.stream()
                        .map(it -> new JingcaiCardSender.AiCardItem(it.title(), it.desc(), it.url()))
                        .toList();
                int delivered = cardSender.sendAiCard(newsDigestService.title(), aiItems,
                        cardSender.bannerUrl("news"),
                        List.of(new JingcaiCardSender.CardButton("📰 资讯中心", props.getNewsCardLink()),
                                new JingcaiCardSender.CardButton("📊 分析中心", props.getAnalysisCardLink())),
                        newsReceivers, "jingcai-news-ai-" + LocalDate.now().format(YMD) + "-");
                taskIds.put(groupKey, (long) delivered);
            } else if ("INTERACTIVE_CARD".equalsIgnoreCase(props.getCardMode())) {
                // 路线 B：钉钉互动卡片（按已发布模板渲染，逐接收人投放到 IM 机器人单聊）
                Map<String, String> mediaMap = Map.of();
                byte[] banner = newsDigestService.buildBanner();
                if (props.isBannerEnabled() && banner != null && banner.length > 0) {
                    mediaMap = Map.of("banner", cardSender.uploadMedia(banner));
                }
                int delivered = cardSender.sendInteractiveCard(newsDigestService.buildCardParamMap(items),
                        mediaMap, newsReceivers, "jingcai-news-" + LocalDate.now().format(YMD) + "-");
                taskIds.put(groupKey, (long) delivered);
            } else if ("TUWEN_CARD".equalsIgnoreCase(props.getCardMode())) {
                // 轻量级互动卡片（官方内置图文模板 TuWenCard01）：会话内直接内联渲染富卡片
                // （封面图 + 标题 + 序号资讯条目 + 底部双按钮），逐接收人投放到 IM 机器人单聊
                List<JingcaiCardSender.AiCardItem> tuwenItems = items.stream()
                        .map(it -> new JingcaiCardSender.AiCardItem(it.title(), it.desc(), it.url()))
                        .toList();
                int delivered = cardSender.sendTuWenCard(newsDigestService.title(), tuwenItems,
                        newsDigestService.buildBanner(),
                        List.of(new JingcaiCardSender.CardButton("📰 资讯中心", props.getNewsCardLink()),
                                new JingcaiCardSender.CardButton("📊 分析中心", props.getAnalysisCardLink())),
                        newsReceivers, "jingcai-news-tuwen-" + LocalDate.now().format(YMD) + "-");
                taskIds.put(groupKey, (long) delivered);
            } else if ("ROBOT_CARD".equalsIgnoreCase(props.getCardMode())) {
                // 机器人单聊 markdown 卡片：会话气泡内直接内联渲染完整详情
                // （封面图 + 标题 + 序号资讯条目 + 底部双链接），全客户端版本支持、无需卡片模板，
                // 省去"预览卡片/查看详情"二次点击
                List<JingcaiCardSender.AiCardItem> robotItems = items.stream()
                        .map(it -> new JingcaiCardSender.AiCardItem(it.title(), it.desc(), it.url()))
                        .toList();
                int delivered = cardSender.sendMarkdownCard(newsDigestService.title(), robotItems,
                        cardSender.bannerUrl("news"),
                        List.of(new JingcaiCardSender.CardButton("📰 资讯中心", props.getNewsCardLink()),
                                new JingcaiCardSender.CardButton("📊 分析中心", props.getAnalysisCardLink())),
                        newsReceivers);
                taskIds.put(groupKey, (long) delivered);
            } else {
                String markdown = newsDigestService.buildMarkdown();
                taskIds.put(groupKey, cardSender.sendDigest(newsDigestService.title(), markdown, newsReceivers,
                        List.of(new JingcaiCardSender.CardButton("资讯中心", props.getNewsCardLink()),
                                new JingcaiCardSender.CardButton("分析中心", props.getAnalysisCardLink())),
                        newsDigestService.buildBanner(), "news"));
            }
        } else {
            log.info("市场部/产品部分组无接收人，跳过资讯每日精选推送");
        }
        return new DeptPushReport(groups, taskIds);
    }
}
