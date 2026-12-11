package com.example.ums.admin.web;

import com.example.ums.content.service.MarketMetricExtractionService;
import com.example.ums.content.service.MarketMetricExtractionService.ExtractionReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 「报告/数据集→结构化指标」AI 抽取管理接口（排期#13）。
 *
 * <p>xxl-job 定时任务（marketMetricExtractJob）的兜底手动触发 + 历史回填入口。
 * 权限：/api/v1/admin/** → ADMIN（SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/admin/analysis/market-metrics")
@RequiredArgsConstructor
@Slf4j
public class AdminMarketMetricExtractionController {

    private final MarketMetricExtractionService extractionService;

    /**
     * 为 F 层信源最新发布日（或指定发布日）执行指标抽取（按 news_id 幂等，重复触发零 token）。
     * 示例：POST /api/v1/admin/analysis/market-metrics/extract
     *       POST /api/v1/admin/analysis/market-metrics/extract?date=2026-11-25&force=true（重抽）
     */
    @PostMapping("/extract")
    public ExtractionReport extract(@RequestParam(defaultValue = "false") boolean force,
                                    @RequestParam(required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        log.info("管理端手动触发市场指标抽取 force={} date={}", force, date);
        return date != null ? extractionService.extractForDate(date, force)
                : extractionService.extractForLatest(force);
    }

    /**
     * 指定日期区间（含端点）逐日回填指标（历史窗口补齐，如 T-H01 历史报告回填）。
     * 示例：POST /api/v1/admin/analysis/market-metrics/extract-range?dateFrom=2026-09-01&dateTo=2026-09-30
     */
    @PostMapping("/extract-range")
    public List<ExtractionReport> extractRange(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "false") boolean force) {
        log.info("管理端手动触发市场指标区间回填 force={} dateFrom={} dateTo={}", force, dateFrom, dateTo);
        return extractionService.extractRange(dateFrom, dateTo, force);
    }
}
