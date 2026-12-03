package com.example.ums.push.jingcai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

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
            String markdown = newsDigestService.buildMarkdown();
            if (markdown != null) {
                taskIds.put(JingcaiReceiverResolver.DEPT_MARKETING + "+" + JingcaiReceiverResolver.DEPT_PRODUCT,
                        cardSender.sendDigest(newsDigestService.title(), markdown, newsReceivers,
                                List.of(new JingcaiCardSender.CardButton("资讯中心", props.getNewsCardLink()),
                                        new JingcaiCardSender.CardButton("分析中心", props.getAnalysisCardLink())),
                                newsDigestService.buildBanner(), "news"));
            } else {
                log.warn("资讯每日精选无当日内容，跳过市场部/产品部推送");
            }
        } else {
            log.info("市场部/产品部分组无接收人，跳过资讯每日精选推送");
        }
        return new DeptPushReport(groups, taskIds);
    }
}
