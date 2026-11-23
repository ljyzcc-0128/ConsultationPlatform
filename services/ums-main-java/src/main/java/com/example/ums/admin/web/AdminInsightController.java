package com.example.ums.admin.web;

import com.example.ums.insight.service.InsightAnalysisService;
import com.example.ums.insight.service.InsightDimensionBriefService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * BESS 行业情报生成管理接口。
 *
 * <p>对 cp_news 已采集资讯批量执行 AI 实质性分析（BESS 情报规范），
 * 生成 cp_industry_insight 行。幂等：news_id 唯一，默认只处理尚无情报行的资讯；
 * force=true 重生成已有情报行的最新资讯（覆盖更新，insightId 不变）。
 * 权限：/api/v1/admin/** → ADMIN（SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/admin/insights")
@RequiredArgsConstructor
@Slf4j
public class AdminInsightController {

    private final InsightAnalysisService insightAnalysisService;
    private final InsightDimensionBriefService dimensionBriefService;

    /**
     * 批量生成情报。
     * 示例：POST /api/v1/admin/insights/generate?limit=20&force=false
     */
    @PostMapping("/generate")
    public InsightAnalysisService.GenerationReport generate(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "false") boolean force) {
        log.info("管理端手动触发情报生成 limit={} force={}", limit, force);
        return insightAnalysisService.generateBatch(limit, force);
    }

    /**
     * 手动生成（或重生成）四维度每日分析：按指定日期过滤各维度情报事件，
     * LLM 分析该批事件整体传递的信号（分析结论，非事件总结）。
     * 示例：POST /api/v1/admin/insights/dimension-briefs?date=2026-11-09
     */
    @PostMapping("/dimension-briefs")
    public java.util.Map<String, Object> generateDimensionBriefs(
            @RequestParam(required = false) String date) {
        java.time.LocalDate briefDate;
        try {
            briefDate = date != null && !date.isBlank()
                    ? java.time.LocalDate.parse(date.trim()) : java.time.LocalDate.now();
        } catch (Exception e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "日期格式非法，应为 yyyy-MM-dd");
        }
        log.info("管理端手动触发四维度每日分析生成 briefDate={}", briefDate);
        int success = dimensionBriefService.generateAll(briefDate);
        return java.util.Map.of("briefDate", briefDate.toString(), "successDimensions", success);
    }
}
