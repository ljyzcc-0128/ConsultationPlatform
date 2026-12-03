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
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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

    /**
     * 构建资讯每日精选卡片 markdown。
     *
     * @return 卡片正文；最新采集日无资讯时返回 null（调用方跳过本次推送）
     */
    public String buildMarkdown() {
        LocalDate latest = latestPublishDate();
        if (latest == null) {
            log.warn("资讯每日精选：库中无资讯数据，跳过推送");
            return null;
        }
        List<CpNews> news = newsOfDay(latest);
        if (news.isEmpty()) {
            return null;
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

        StringBuilder md = new StringBuilder();
        int idx = 1;
        for (CpNews n : top) {
            String itemTitle = sanitize(n.getTitle());
            String url = detailUrl(n.getArticleId());
            if (url != null) {
                md.append("[").append("**").append(idx).append(". ").append(itemTitle)
                        .append("**").append("](").append(url).append(")\n\n");
            } else {
                md.append("**").append(idx).append(". ").append(itemTitle).append("**\n\n");
            }
            String summary = n.getSummary();
            if (summary != null && !summary.isBlank()) {
                md.append("> ").append(truncate(sanitize(summary), 90)).append("\n\n");
            }
            idx++;
        }
        md.append("---\n点击下方按钮查看更多 AI 分析资讯");
        return md.toString();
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
