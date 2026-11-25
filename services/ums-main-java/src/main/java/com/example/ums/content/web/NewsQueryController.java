package com.example.ums.content.web;

import com.example.ums.content.dto.NewsDetailDto;
import com.example.ums.content.dto.NewsListItemDto;
import com.example.ums.content.dto.NewsPageDto;
import com.example.ums.content.dto.SourceLatestDto;
import com.example.ums.content.service.NewsQueryService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 内容查询 REST 接口（对前端/小程序）。
 * 契约收口：/api/news 与 /api/v1/contents 同一套方法，分页结构、参数名统一。
 */
@RestController
@RequiredArgsConstructor
public class NewsQueryController {

    private final NewsQueryService newsQueryService;

    /**
     * 资讯时间线（游标分页）。
     * 示例：GET /api/news?limit=5&sourceId=CN-01&category=BESS
     * 资讯中心筛选：region/dimension 为 AI 分析字段，q 匹配标题/AI 摘要。
     * 契约收口：GET /api/v1/contents 等价同方法。
     */
    @GetMapping(path = { "/api/news", "/api/v1/contents" })
    public NewsPageDto listTimeline(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String sourceId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String dimension,
            @RequestParam(required = false) String q) {
        try {
            return newsQueryService.listTimeline(cursor, limit, sourceId, category,
                    language, dateFrom, dateTo, region, dimension, q);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /**
     * 信源视图：每个信源最新一条资讯 + 入库总数。
     * 契约收口：GET /api/v1/contents/sources-latest 等价同方法。
     */
    @GetMapping(path = { "/api/news/sources-latest", "/api/v1/contents/sources-latest" })
    public List<SourceLatestDto> listSourceLatest() {
        return newsQueryService.listSourceLatest();
    }

    /**
     * 资讯详情（含正文与政策分析）。
     * 契约收口：GET /api/v1/contents/{articleId} 等价同方法。
     */
    @GetMapping(path = { "/api/news/{articleId}", "/api/v1/contents/{articleId}" })
    public ResponseEntity<NewsDetailDto> getDetail(@PathVariable String articleId) {
        NewsDetailDto detail = newsQueryService.getDetail(articleId);
        if (detail == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(detail);
    }

    /**
     * 最新数据日（库内 MAX(publish_date)，60s 缓存；空表 date=null）。
     * 资讯中心 / 分析中心"默认当天"筛选改为默认该日期：采集资讯发布时间通常为前一天，
     * 按客户端"今天"筛选恒为空。前端默认日期三级回退：URL ?date= → 本端点 → 客户端当天。
     * 契约收口：GET /api/v1/contents/latest-data-date 等价同方法。
     */
    @GetMapping(path = { "/api/news/latest-data-date", "/api/v1/contents/latest-data-date" })
    public Map<String, LocalDate> latestDataDate() {
        // singletonMap 允许 null 值（Map.of 不允许）
        return Collections.singletonMap("date", newsQueryService.latestDataDate());
    }
}
