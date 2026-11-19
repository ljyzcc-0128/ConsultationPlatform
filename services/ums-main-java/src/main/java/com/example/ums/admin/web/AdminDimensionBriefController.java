package com.example.ums.admin.web;

import com.example.ums.content.service.DimensionDailyBriefService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分析中心维度每日 AI 综述管理接口。
 *
 * <p>XXL-JOB 定时任务（dimensionBriefJob）的兜底手动触发入口：
 * 默认走 source_digest 缓存（未变化零 token），force=true 强制重生成。
 * 权限：/api/v1/admin/** → ADMIN（SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/admin/analysis/daily-brief")
@RequiredArgsConstructor
@Slf4j
public class AdminDimensionBriefController {

    private final DimensionDailyBriefService dimensionDailyBriefService;

    /**
     * 为最新发布日生成/刷新四维度综述。
     * 示例：POST /api/v1/admin/analysis/daily-brief/generate?force=false
     */
    @PostMapping("/generate")
    public DimensionDailyBriefService.GenerationReport generate(
            @RequestParam(defaultValue = "false") boolean force) {
        log.info("管理端手动触发维度综述生成 force={}", force);
        return dimensionDailyBriefService.generateForLatest(force);
    }
}
