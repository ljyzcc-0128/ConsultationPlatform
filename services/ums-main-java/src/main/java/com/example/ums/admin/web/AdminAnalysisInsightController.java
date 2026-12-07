package com.example.ums.admin.web;

import com.example.ums.content.service.AnalysisInsightService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分析中心卡片级 AI 分析与预测管理接口。
 *
 * <p>XXL-JOB 定时任务（analysisInsightJob）的手动触发入口：默认走 input_digest 缓存
 * （未变化零 token），force=true 强制重生成。可只触发单张卡片（cardKey）。
 * 权限：/api/v1/admin/** → ADMIN（SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/admin/analysis/insight")
@RequiredArgsConstructor
@Slf4j
public class AdminAnalysisInsightController {

    private final AnalysisInsightService analysisInsightService;

    /**
     * 生成/刷新卡片级 AI 分析与预测。
     * 示例：POST /api/v1/admin/analysis/insight/generate?force=false
     *      POST /api/v1/admin/analysis/insight/generate?cardKey=market_trend&force=true
     */
    @PostMapping("/generate")
    public AnalysisInsightService.GenerationReport generate(
            @RequestParam(defaultValue = "false") boolean force,
            @RequestParam(required = false) String cardKey) {
        log.info("管理端手动触发卡片 AI 分析生成 force={} cardKey={}", force, cardKey);
        if (cardKey != null && !cardKey.isBlank()) {
            return analysisInsightService.generateForCard(cardKey, force);
        }
        return analysisInsightService.generateForLatest(force);
    }
}
