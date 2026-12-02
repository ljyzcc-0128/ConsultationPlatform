package com.example.ums.admin.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.content.service.CompetitorEventExtractionService;
import com.example.ums.content.service.CompetitorEventExtractionService.ExtractionReport;
import com.example.ums.processing.mapper.CompetitorEventMapper;
import com.example.ums.processing.model.CpCompetitorEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 竞对事件 AI 抽取管理接口（数据获取方案·质量控制环节的后台闭环）。
 *
 * <p>XXL-JOB 定时任务（competitorEventExtractJob）的兜底手动触发 + 低置信事件
 * 「待人工确认」审核流：业务方确认后发布进竞品页/首页 KPI，驳回则删除（可随
 * 采集批次重抽）。权限：/api/v1/admin/** → ADMIN（SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/admin/analysis/competitor-events")
@RequiredArgsConstructor
@Slf4j
public class AdminCompetitorExtractionController {

    private final CompetitorEventExtractionService extractionService;
    private final CompetitorEventMapper competitorEventMapper;

    /**
     * 为最新发布日（或指定发布日）执行竞对事件抽取（按 news_id 幂等，重复触发零 token）。
     * 示例：POST /api/v1/admin/analysis/competitor-events/extract
     *       POST /api/v1/admin/analysis/competitor-events/extract?date=2026-11-25（历史回填）
     */
    @PostMapping("/extract")
    public ExtractionReport extract(@RequestParam(defaultValue = "false") boolean force,
                                    @RequestParam(required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        log.info("管理端手动触发竞对事件抽取 force={} date={}", force, date);
        return date != null ? extractionService.extractForDate(date, force)
                : extractionService.extractForLatest(force);
    }

    /**
     * 指定日期区间（含端点）逐日回填竞对事件（历史窗口补齐）。
     * 示例：POST /api/v1/admin/analysis/competitor-events/extract-range?dateFrom=2026-11-01&dateTo=2026-11-30
     */
    @PostMapping("/extract-range")
    public List<ExtractionReport> extractRange(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "false") boolean force) {
        log.info("管理端手动触发竞对事件区间回填 force={} dateFrom={} dateTo={}", force, dateFrom, dateTo);
        return extractionService.extractRange(dateFrom, dateTo, force);
    }

    /** 待人工确认列表（低置信 PENDING 事件，join 企业名与溯源新闻标题）。 */
    @GetMapping("/pending")
    public List<Map<String, Object>> pending() {
        return competitorEventMapper.selectPendingReview();
    }

    /**
     * 审核单条事件：approve=true 确认发布（PENDING → PUBLISHED），
     * approve=false 驳回删除（记录不展示，随新闻重抽可再生成）。
     * 示例：POST /api/v1/admin/analysis/competitor-events/{id}/review?approve=true
     */
    @PostMapping("/{id}/review")
    public Map<String, Object> review(@PathVariable long id, @RequestParam boolean approve) {
        LambdaQueryWrapper<CpCompetitorEvent> qw = new LambdaQueryWrapper<>();
        qw.eq(CpCompetitorEvent::getId, id)
          .eq(CpCompetitorEvent::getReviewStatus, "PENDING");
        CpCompetitorEvent row = competitorEventMapper.selectOne(qw);
        if (row == null) {
            return Map.of("success", false, "message", "待审核事件不存在或已处理: id=" + id);
        }
        if (approve) {
            row.setReviewStatus("PUBLISHED");
            competitorEventMapper.updateById(row);
            log.info("竞对事件审核通过 id={} title={}", id, row.getTitle());
            return Map.of("success", true, "message", "已发布", "id", id);
        }
        competitorEventMapper.deleteById(id);
        log.info("竞对事件审核驳回删除 id={} title={}", id, row.getTitle());
        return Map.of("success", true, "message", "已驳回删除", "id", id);
    }
}
