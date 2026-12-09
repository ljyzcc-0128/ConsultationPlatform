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

        // 测试阶段固定接收人覆盖：配置非空时所有分支只推给固定 userid（测试环境 cp_user 数据不可投递）
        List<String> fixedReceivers = props.cardTestUserIdList();
        if (!fixedReceivers.isEmpty()) {
            log.info("测试模式：部门分组接收人被固定覆盖为 {}", fixedReceivers);
            groups = new LinkedHashMap<>();
            groups.put(JingcaiReceiverResolver.DEPT_SUPPLY_CHAIN, fixedReceivers);
            groups.put(JingcaiReceiverResolver.DEPT_MARKETING, fixedReceivers);
        }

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
            // 互动卡片（卡片平台模板）空列表也照常推送，由模板 emptyText 兜底
            boolean interactive = "INTERACTIVE_CARD".equalsIgnoreCase(props.getCardMode());
            if (items.isEmpty() && !interactive) {
                log.warn("资讯每日精选无当日内容，跳过市场部/产品部推送");
            } else if (interactive) {
                // 钉钉互动卡片：按卡片平台每日精选模板（7ecfebac，真机已验证）渲染，
                // 按部门分组逐接收人投放到 IM 机器人单聊。变量名与模板严格一致
                // （bannerTitle/dateText/newsList/...），必填缺失直接终止并告警。
                // outTrackId 前缀按日期（不含运行时间戳）：同日重复推送命中同卡，跳过不重复投递
                Map<String, Object> vars = newsDigestService.buildGroupCardVariables(items, cardSender.bannerUrl("news"));
                int delivered = cardSender.sendInteractiveCard(vars, Map.of(), newsReceivers,
                        "jingcai-news-" + LocalDate.now().format(YMD) + "-");
                taskIds.put(groupKey, (long) delivered);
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
            } else if ("STD_CARD".equalsIgnoreCase(props.getCardMode())) {
                // 互动卡片（普通版，内置模板 StandardCard）：正文由数据字段渲染
                // （4:1 扁头图 + 序号资讯数据模块），底部为可自定义配色的真按钮
                // （status=primary/normal，openLink 跳转），无需卡片平台模板，投放到 IM 机器人单聊
                List<JingcaiCardSender.AiCardItem> stdItems = items.stream()
                        .map(it -> new JingcaiCardSender.AiCardItem(it.title(), subLine(it), it.url()))
                        .toList();
                int delivered = cardSender.sendStandardCard(newsDigestService.title(), stdItems,
                        newsDigestService.buildCompactBanner(),
                        newsDigestService.renderBadges(stdItems.size()),
                        List.of(new JingcaiCardSender.CardButton("资讯中心", props.getNewsCardLink()),
                                new JingcaiCardSender.CardButton("分析中心", props.getAnalysisCardLink())),
                        newsReceivers);
                taskIds.put(groupKey, (long) delivered);
            } else if ("ROBOT_CARD".equalsIgnoreCase(props.getCardMode())
                    || "TUWEN_CARD".equalsIgnoreCase(props.getCardMode())) {
                // 机器人单聊卡片：正文为「整卡渲染图」（头图 + 橙/蓝/绿序号资讯合成为一张图，
                // 还原设计稿视觉），底部走 action card 原生真按钮（资讯中心 / 分析中心，可点击跳转）。
                // 全客户端版本支持、无需卡片模板。
                // 注：TUWEN_CARD 为历史取值，已废弃（钉钉内置 TuWenCard01 只渲染 header+封面、
                // 丢弃正文与按钮），命中时统一走本实现，避免旧配置继续产出残缺卡片
                // 整卡图走钉钉媒体库 media_id 交付（钉钉托管、客户端直连），不依赖 URL 可达，规避破图
                byte[] cardImage = newsDigestService.buildCardImage(items);
                int delivered = cardSender.sendCardImage(newsDigestService.title(), cardImage,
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

    /**
     * 资讯条目副行文案：优先摘要；摘要为空时用「来源 · 时间」兜底（真实数据多为无摘要的招投标公告）。
     *
     * @return 副行文案；均无内容时返回空串（卡片将不渲染该行）
     */
    private static String subLine(NewsDigestService.DigestItem it) {
        if (it.desc() != null && !it.desc().isBlank()) {
            return it.desc();
        }
        StringBuilder sb = new StringBuilder();
        if (it.source() != null && !it.source().isBlank()) {
            sb.append(it.source());
        }
        if (it.timeText() != null && !it.timeText().isBlank()) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(it.timeText());
        }
        return sb.toString();
    }
}
