package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.content.dto.NewsDetailDto;
import com.example.ums.content.dto.NewsListItemDto;
import com.example.ums.content.dto.NewsPageDto;
import com.example.ums.content.dto.SourceLatestDto;
import com.example.ums.content.service.NewsQueryService;
import com.example.ums.content.util.CursorCodec;
import com.example.ums.processing.mapper.NewsAnalysisMapper;
import com.example.ums.processing.mapper.NewsContentMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsAnalysis;
import com.example.ums.processing.model.CpNewsContent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class NewsQueryServiceImpl implements NewsQueryService {

    private static final int MAX_LIMIT = 50;
    private static final int DEFAULT_LIMIT = 20;
    /** 最新数据日内存缓存时长：采集频率为小时级，60s 足够新鲜且挡住首页高频重复查询 */
    private static final long LATEST_DATE_CACHE_MS = 60_000L;

    private volatile LocalDate cachedLatestDate;
    private volatile long latestDateCacheAt;

    private final NewsMapper newsMapper;
    private final NewsContentMapper newsContentMapper;
    private final NewsAnalysisMapper newsAnalysisMapper;
    private final ObjectMapper objectMapper;

    @Override
    public NewsPageDto listTimeline(String cursor, int limit, String sourceId, String category,
            String language, LocalDate dateFrom, LocalDate dateTo,
            String region, String dimension, String q) {
        int pageSize = normalizeLimit(limit);
        LambdaQueryWrapper<CpNews> wrapper = new LambdaQueryWrapper<CpNews>()
                .orderByDesc(CpNews::getPublishDate) // NULL 默认排 DESC 末尾（无发布日期数据）
                .orderByDesc(CpNews::getArticleId); // 同日复合游标稳定排序
        if (cursor != null && !cursor.isBlank()) {
            CursorCodec.Cursor c = CursorCodec.decode(cursor);
            wrapper.and(w -> w.lt(CpNews::getPublishDate, c.publishDate())
                    .or(w2 -> w2.eq(CpNews::getPublishDate, c.publishDate())
                            .lt(CpNews::getArticleId, c.articleId())));
        }
        if (sourceId != null && !sourceId.isBlank()) {
            wrapper.eq(CpNews::getSourceId, sourceId.trim());
        }
        if (category != null && !category.isBlank()) {
            // JSON 数组元素匹配：JSON_CONTAINS(category, JSON_QUOTE({0}))，
            // 由 MySQL JSON_QUOTE 负责转义，避免用户输入含引号破坏 JSON 字面量（语义注入）
            wrapper.apply("JSON_CONTAINS(category, JSON_QUOTE({0}))", category.trim());
        }
        if (language != null && !language.isBlank()) {
            wrapper.eq(CpNews::getLanguage, language.trim());
        }
        if (dateFrom != null) {
            wrapper.ge(CpNews::getPublishDate, dateFrom);
        }
        if (dateTo != null) {
            wrapper.le(CpNews::getPublishDate, dateTo);
        }
        if (region != null && !region.isBlank()) {
            // AI 分析字段在 cp_news_analysis（1:1），EXISTS 过滤避免 join 放大
            wrapper.apply("EXISTS (SELECT 1 FROM cp_news_analysis a "
                    + "WHERE a.news_id = article_id AND a.region = {0})", region.trim());
        }
        if (dimension != null && !dimension.isBlank()) {
            wrapper.apply("EXISTS (SELECT 1 FROM cp_news_analysis a "
                    + "WHERE a.news_id = article_id AND a.dimension = {0})", dimension.trim());
        }
        if (q != null && !q.isBlank()) {
            String kw = q.trim();
            wrapper.and(w -> w.like(CpNews::getTitle, kw).or().like(CpNews::getSummary, kw));
        }

        // limit+1 探测是否还有下一页
        List<CpNews> rows = newsMapper.selectList(wrapper.last("LIMIT " + (pageSize + 1)));
        boolean hasMore = rows.size() > pageSize;
        List<CpNews> page = hasMore ? rows.subList(0, pageSize) : rows;

        List<NewsListItemDto> items = enrichWithAnalysis(page);
        String nextCursor = hasMore && !page.isEmpty()
                ? CursorCodec.encode(page.get(page.size() - 1).getPublishDate(),
                        page.get(page.size() - 1).getArticleId())
                : null;
        return new NewsPageDto(items, nextCursor, hasMore);
    }

    /** 批量取本页 AI 分析行，填充 region/dimension/importanceScore（无分析行为 null，1 次批量查询） */
    private List<NewsListItemDto> enrichWithAnalysis(List<CpNews> page) {
        if (page.isEmpty()) {
            return List.of();
        }
        List<String> ids = page.stream().map(CpNews::getArticleId).toList();
        Map<String, CpNewsAnalysis> analysisMap = newsAnalysisMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(CpNewsAnalysis::getNewsId, a -> a));
        return page.stream()
                .map(n -> toListItem(n, analysisMap.get(n.getArticleId())))
                .toList();
    }

    @Override
    @Cacheable(cacheNames = "sourceLatest")
    public List<SourceLatestDto> listSourceLatest() {
        Map<String, Long> counts = newsMapper.selectSourceCounts().stream()
                .collect(Collectors.toMap(
                        m -> (String) m.get("sourceId"),
                        m -> ((Number) m.get("cnt")).longValue()));
        return newsMapper.selectLatestPerSource().stream()
                .map(n -> new SourceLatestDto(toListItem(n, null), counts.getOrDefault(n.getSourceId(), 0L)))
                .toList();
    }

    @Override
    @Cacheable(cacheNames = "newsDetail", key = "#articleId", unless = "#result == null")
    public NewsDetailDto getDetail(String articleId) {
        CpNews news = newsMapper.selectById(articleId);
        if (news == null) {
            return null;
        }
        CpNewsContent content = newsContentMapper.selectById(articleId);
        CpNewsAnalysis analysis = newsAnalysisMapper.selectById(articleId);
        NewsListItemDto base = toListItem(news, analysis);
        NewsDetailDto.AnalysisDto analysisDto = analysis != null
                ? new NewsDetailDto.AnalysisDto(analysis.getRegion(), analysis.getDimension(),
                        parseCategory(analysis.getCoreViews()), analysis.getImpact(),
                        analysis.getOpportunity(), analysis.getImportanceScore(),
                        analysis.getPolicyPoints(), analysis.getIndustryImpact(),
                        analysis.getCompanySuggestions())
                : null;
        return new NewsDetailDto(base.articleId(), base.sourceId(), base.sourceName(),
                base.title(), base.originalUrl(), base.publishDate(), base.publishTime(),
                base.author(), base.language(), base.category(), base.summary(),
                base.duplicateGroupId(),
                content != null ? content.getBody() : null, analysisDto);
    }

    private NewsListItemDto toListItem(CpNews n, CpNewsAnalysis a) {
        return new NewsListItemDto(n.getArticleId(), n.getSourceId(), n.getSourceName(),
                n.getTitle(), n.getOriginalUrl(), n.getPublishDate(), n.getPublishTime(),
                n.getAuthor(), n.getLanguage(), parseCategory(n.getCategory()),
                n.getSummary(), n.getDuplicateGroupId(),
                a != null ? a.getRegion() : null,
                a != null ? a.getDimension() : null,
                a != null ? a.getImportanceScore() : null);
    }

    /** JSON 字符串数组文本（如 ["BESS","Policy"]）→ List；用于 category 与 analysis.coreViews，空或格式错返回 null */
    private List<String> parseCategory(String categoryJson) {
        if (categoryJson == null || categoryJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(categoryJson, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return null;
        }
    }

    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    @Override
    public LocalDate latestDataDate() {
        LocalDate cached = cachedLatestDate;
        if (cached != null && System.currentTimeMillis() - latestDateCacheAt < LATEST_DATE_CACHE_MS) {
            return cached;
        }
        LocalDate latest = newsMapper.selectLatestPublishDate();
        if (latest != null) {
            // 只缓存非空结果：空表期间不固化 null，首批数据入库后立即可见
            cachedLatestDate = latest;
            latestDateCacheAt = System.currentTimeMillis();
        }
        return latest;
    }
}
