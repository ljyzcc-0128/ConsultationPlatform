package com.example.ums.push.jingcai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.processing.mapper.NewsAnalysisMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsAnalysis;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 资讯每日精选卡片（市场部 / 产品部定向推送，内容模板见推送设计稿）。
 *
 * <p>数据：最新采集日（MAX(publish_date)）资讯按 AI 重要性评分（importance_score 0-100，
 * cp_news_analysis）降序取 Top3；无 AI 分析行时按发布时间降序兜底。
 *
 * <p>卡片形态（对齐模板）：顶部整幅封面图（见 {@link JingcaiBannerRenderer}）+ 3 条
 * （加粗可点击标题 + 摘要引用行），底部"资讯中心 / 分析中心"双按钮
 * （JingcaiCardSender 多按钮模式，链接走 ums.jingcai.news-card-link / analysis-card-link 的 IAM SSO 深链）。
 */
@Component
@RequiredArgsConstructor
public class NewsDigestService {

    private static final Logger log = LoggerFactory.getLogger(NewsDigestService.class);
    private static final DateTimeFormatter CN_DATE = DateTimeFormatter.ofPattern("M月d日");
    private static final DateTimeFormatter TIME_TEXT = DateTimeFormatter.ofPattern("M月d日 HH:mm");

    private final NewsMapper newsMapper;
    private final NewsAnalysisMapper newsAnalysisMapper;
    private final JingcaiProperties props;
    private final JingcaiBannerRenderer bannerRenderer;

    /** 卡片标题：每日精选 · M月d日 */
    public String title() {
        return "每日精选 · " + LocalDate.now().format(CN_DATE);
    }

    /** 卡片封面图 PNG（顶部整幅图），渲染失败返回 null 由发送方跳过 */
    public byte[] buildBanner() {
        return bannerRenderer.renderDailyDigest();
    }

    /** 互动卡片普通版头图 PNG（1280×320，4:1 扁横幅），渲染失败返回 null 由发送方跳过 */
    public byte[] buildCompactBanner() {
        return bannerRenderer.renderCompactDigest();
    }

    /** 序号徽标 PNG 列表（1..count，橙 / 蓝 / 绿循环），供互动卡片 markdown icon 使用 */
    public List<byte[]> renderBadges(int count) {
        List<byte[]> out = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            out.add(bannerRenderer.renderBadge(i));
        }
        return out;
    }

    /** 整卡图 PNG（头图 + 序号资讯合成为一张图），渲染失败返回 null 由发送方跳过 */
    public byte[] buildCardImage(List<DigestItem> items) {
        return bannerRenderer.renderNewsCard(items);
    }

    /**
     * 单条精选资讯（action_card markdown、AI 卡片、互动卡片模板变量共用的结构化条目）。
     *
     * @param tag      分类标签（cp_news.category，可空）
     * @param source   资讯来源（cp_news.source_name，可空）
     * @param timeText 发布时间展示文本（M月d日 HH:mm，可空）
     */
    public record DigestItem(String title, String desc, String url, String tag, String source, String timeText) {
    }

    /**
     * 取最新采集日 Top3 资讯条目。
     *
     * @return 条目列表；最新采集日无资讯时返回空列表（调用方跳过本次推送）
     */
    public List<DigestItem> buildItems() {
        LocalDate latest = latestPublishDate();
        if (latest == null) {
            log.warn("资讯每日精选：库中无资讯数据，跳过推送");
            return List.of();
        }
        List<CpNews> news = newsOfDay(latest);
        if (news.isEmpty()) {
            return List.of();
        }

        Map<String, CpNewsAnalysis> analysisMap = loadAnalysis(news);
        List<CpNews> top = news.stream()
                .sorted(Comparator.comparingInt((CpNews n) -> {
                    CpNewsAnalysis a = analysisMap.get(n.getArticleId());
                    return a != null && a.getImportanceScore() != null ? a.getImportanceScore() : -1;
                }).reversed()
                        .thenComparing(CpNews::getPublishTime,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .limit(3)
                .toList();

        List<DigestItem> items = new ArrayList<>();
        for (CpNews n : top) {
            String summary = n.getSummary();
            String desc = (summary == null || summary.isBlank()) ? "" : truncate(sanitize(summary), 90);
            items.add(new DigestItem(truncate(sanitize(n.getTitle()), 60), desc,
                    detailUrl(n.getArticleId()), truncate(sanitize(n.getCategory()), 12),
                    truncate(sanitize(n.getSourceName()), 20), timeText(n.getPublishTime())));
        }
        return items;
    }

    /**
     * 构建资讯每日精选卡片 markdown（action_card 路径）。
     *
     * @return 卡片正文；最新采集日无资讯时返回 null（调用方跳过本次推送）
     */
    public String buildMarkdown() {
        List<DigestItem> items = buildItems();
        if (items.isEmpty()) {
            return null;
        }
        StringBuilder md = new StringBuilder();
        int idx = 1;
        for (DigestItem item : items) {
            if (item.url() != null) {
                md.append("[**").append(idx).append(". ").append(item.title())
                        .append("**](").append(item.url()).append(")\n\n");
            } else {
                md.append("**").append(idx).append(". ").append(item.title()).append("**\n\n");
            }
            if (!item.desc().isEmpty()) {
                md.append("> ").append(item.desc()).append("\n\n");
            }
            idx++;
        }
        md.append("---\n点击下方按钮查看更多 AI 分析资讯");
        return md.toString();
    }

    // 互动卡片固定文案（标题 / 副标题由后端下发；按钮文案与跳转链接在卡片模板内固定）
    static final String BANNER_TITLE = "储能资讯平台";
    static final String BANNER_SUB = "每日精选";

    // 群聊每日精选互动卡片固定文案（模板变量 bannerTitle / bannerSub / emptyText）
    static final String GROUP_BANNER_TITLE = "储能资讯平台 · 每日精选";
    static final String GROUP_BANNER_SUB = "AI 加工的重点储能资讯速览";
    static final String GROUP_EMPTY_TEXT = "今日暂无精选资讯，可进入资讯中心查看全部内容。";

    /** 群推送条目跳转链接来源标记（用于 H5 端统计卡片渠道流量） */
    static final String GROUP_SOURCE_TAG = "dingtalk_daily";

    /** 群卡片日期展示文本（2026年12月9日） */
    private static final DateTimeFormatter CN_DATE_LONG = DateTimeFormatter.ofPattern("yyyy年M月d日");

    /**
     * 构建钉钉互动卡片固定模板变量（即 cardParamMap，数组亦作为其中一个 key）。
     *
     * <p>键名与卡片平台固定模板变量严格一致：cover_img / card_title / card_subtitle /
     * date_text，外加对象数组 news_list（字段 news_title / source / publish_time）。
     * news_list 为空数组时模板列表区自然为空；底部按钮文案与跳转链接在模板内固定，不由后端下发。
     *
     * @param bannerImg 头图公网 URL；为 null/空时传空串，由模板兜底占位图接管
     */
    public Map<String, Object> buildCardVariables(List<DigestItem> items, String bannerImg) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("cover_img", bannerImg == null || bannerImg.isBlank() ? "" : bannerImg.trim());
        map.put("card_title", BANNER_TITLE);
        map.put("card_subtitle", BANNER_SUB);
        map.put("date_text", LocalDate.now().format(CN_DATE));

        List<Map<String, Object>> newsList = new ArrayList<>();
        for (DigestItem it : items) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("news_title", nullToEmpty(it.title()));
            row.put("source", nullToEmpty(it.source()));
            row.put("publish_time", nullToEmpty(it.timeText()));
            newsList.add(row);
        }
        map.put("news_list", newsList);
        return map;
    }

    /**
     * 构建群聊每日精选互动卡片模板变量（变量名与卡片平台每日精选模板严格一致）。
     *
     * <p>变量清单：bannerImg / bannerTitle / bannerSub / dateText / newsCount /
     * newsList（no/tag/title/summary/source/timeText/detailUrl）/
     * btnNewsText / btnAnalyzeText / urlNewsCenter / urlAnalyzeCenter / footerNote / emptyText。
     *
     * <p>预处理规则：标题 60 字、摘要 90 字、标签 12 字、来源 20 字截断（buildItems 已做，
     * 此处仅兜底）；资讯列表为空时正常传空数组由模板 emptyText 兜底；
     * 条目跳转链接统一追加来源标记 src=dingtalk_daily；
     * 选填变量为空时传空串，模板对应组件自动隐藏，不出现 undefined/null。
     *
     * @param items     精选资讯条目（允许为空数组）
     * @param bannerImg 头图公网 https URL；为空时传空串由模板兜底占位图接管
     */
    public Map<String, Object> buildGroupCardVariables(List<DigestItem> items, String bannerImg) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("bannerImg", bannerImg == null || bannerImg.isBlank() ? "" : bannerImg.trim());
        map.put("bannerTitle", GROUP_BANNER_TITLE);
        map.put("bannerSub", GROUP_BANNER_SUB);
        map.put("dateText", LocalDate.now().format(CN_DATE_LONG));
        List<DigestItem> safeItems = items == null ? List.of() : items;
        map.put("newsCount", safeItems.isEmpty() ? "" : "今日精选 " + safeItems.size() + " 条");

        List<Map<String, Object>> newsList = new ArrayList<>();
        int idx = 1;
        for (DigestItem it : safeItems) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("no", String.format("%02d", idx));
            row.put("tag", nullToEmpty(truncate(sanitize(it.tag()), 12)));
            row.put("title", nullToEmpty(truncate(sanitize(it.title()), 60)));
            row.put("summary", nullToEmpty(truncate(sanitize(it.desc()), 90)));
            row.put("source", nullToEmpty(truncate(sanitize(it.source()), 20)));
            row.put("timeText", nullToEmpty(it.timeText()));
            row.put("detailUrl", withSourceTag(it.url()));
            newsList.add(row);
            idx++;
        }
        map.put("newsList", newsList);

        map.put("btnNewsText", "资讯中心");
        map.put("btnAnalyzeText", "分析中心");
        map.put("urlNewsCenter", withSourceTag(props.getNewsCardLink()));
        map.put("urlAnalyzeCenter", withSourceTag(props.getAnalysisCardLink()));
        map.put("footerNote", props.getGroupFooterNote() == null ? "" : props.getGroupFooterNote().trim());
        map.put("emptyText", GROUP_EMPTY_TEXT);
        return map;
    }

    /** 跳转链接统一追加来源标记 src=dingtalk_daily；链接为空或非 http(s) 时原样返回 */
    static String withSourceTag(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String u = url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            return u;
        }
        return u + (u.contains("?") ? "&" : "?") + "src=" + GROUP_SOURCE_TAG;
    }

    private String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private String timeText(LocalDateTime t) {
        return t == null ? "" : t.format(TIME_TEXT);
    }

    /** 条目详情链接：frontBaseUrl + /news/{articleId}；未配置基址返回 null（退化为纯标题） */
    private String detailUrl(String articleId) {
        String base = props.getFrontBaseUrl();
        if (base == null || base.isBlank() || articleId == null || articleId.isBlank()) {
            return null;
        }
        String s = base.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "/news/" + articleId;
    }

    private LocalDate latestPublishDate() {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.select(CpNews::getPublishDate)
          .isNotNull(CpNews::getPublishDate)
          .orderByDesc(CpNews::getPublishDate)
          .last("LIMIT 1");
        CpNews latest = newsMapper.selectOne(qw);
        return latest != null ? latest.getPublishDate() : null;
    }

    private List<CpNews> newsOfDay(LocalDate date) {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.eq(CpNews::getPublishDate, date)
          .orderByDesc(CpNews::getPublishTime);
        List<CpNews> list = newsMapper.selectList(qw);
        return list != null ? list : new ArrayList<>();
    }

    private Map<String, CpNewsAnalysis> loadAnalysis(List<CpNews> news) {
        if (news.isEmpty()) {
            return new HashMap<>();
        }
        List<String> ids = news.stream().map(CpNews::getArticleId).toList();
        List<CpNewsAnalysis> rows = newsAnalysisMapper.selectBatchIds(ids);
        Map<String, CpNewsAnalysis> map = new HashMap<>();
        if (rows != null) {
            for (CpNewsAnalysis a : rows) {
                map.put(a.getNewsId(), a);
            }
        }
        return map;
    }

    private String sanitize(String text) {
        return text == null ? "" : text.replace("\n", " ").replace("\r", " ").trim();
    }

    private String truncate(String text, int max) {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }
}
