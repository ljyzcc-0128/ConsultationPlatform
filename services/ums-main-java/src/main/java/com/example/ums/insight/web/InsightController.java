package com.example.ums.insight.web;

import com.example.ums.insight.dto.InsightDtos.InsightDetailDto;
import com.example.ums.insight.dto.InsightDtos.InsightPageDto;
import com.example.ums.insight.dto.InsightDtos.InsightStatsDto;
import com.example.ums.insight.service.InsightAnalysisService;
import com.example.ums.insight.service.InsightDimensionBriefService;
import com.example.ums.processing.model.CpInsightDimensionBrief;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 分析中心「事件情报」REST 接口（/api/v1/insights/**，登录即可访问）。
 *
 * <p>数据源 cp_industry_insight（AI 实质性分析生成，BESS 情报规范 A–I 模块），
 * 列表/总览自动排除 NO_PUBLISH 归档行与生成失败行。
 */
@RestController
@RequiredArgsConstructor
public class InsightController {

    private final InsightAnalysisService insightAnalysisService;
    private final InsightDimensionBriefService dimensionBriefService;

    /**
     * 情报列表（分页 + 筛选）。
     * 示例：GET /api/v1/insights?page=1&size=20&importance=P1&region=中国&q=容量电价
     * date=yyyy-MM-dd 时按事件日期过滤（分析中心默认仅展示当日数据）。
     */
    @GetMapping("/api/v1/insights")
    public InsightPageDto list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String importance,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String policyStatus,
            @RequestParam(required = false) String publishStatus,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String date) {
        return insightAnalysisService.list(page, size, importance, region,
                category, policyStatus, publishStatus, q, parseDate(date));
    }

    /** yyyy-MM-dd 解析；非空且非法时 400（前端日期选择器保证格式，防御性校验） */
    private java.time.LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(date.trim());
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "日期格式非法，应为 yyyy-MM-dd");
        }
    }

    /** 情报总览统计（分析中心首页聚合 dashboard）。示例：GET /api/v1/insights/stats */
    @GetMapping("/api/v1/insights/stats")
    public InsightStatsDto stats() {
        return insightAnalysisService.stats();
    }

    /** 情报详情（A–I 模块全量 + 原子事实证据追溯）。示例：GET /api/v1/insights/{insightId} */
    @GetMapping("/api/v1/insights/{insightId}")
    public InsightDetailDto detail(@PathVariable String insightId) {
        InsightDetailDto detail = insightAnalysisService.detail(insightId);
        if (detail == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "情报不存在或不可见");
        }
        return detail;
    }

    /**
     * 某维度每日分析（v2.0 文档 5.2 四维度分析，维度子页顶部展示）。
     * date=yyyy-MM-dd 时查指定日期，缺省返回最新一篇。
     * 示例：GET /api/v1/insights/dimension-briefs?dimension=policy&date=2026-11-23
     */
    @GetMapping("/api/v1/insights/dimension-briefs")
    public CpInsightDimensionBrief dimensionBrief(@RequestParam String dimension,
            @RequestParam(required = false) String date) {
        CpInsightDimensionBrief brief = dimensionBriefService.latest(dimension, parseDate(date));
        if (brief == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该维度暂无分析");
        }
        return brief;
    }
}
