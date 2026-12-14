package com.example.ums.scheduler.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.admin.dto.XxlJobInfo;
import com.example.ums.admin.dto.XxlJobPage;
import com.example.ums.admin.mapper.AdminSourceMapper;
import com.example.ums.admin.model.CpSource;
import com.example.ums.admin.service.XxlJobAdminService;
import com.example.ums.scheduler.AnalysisCrawlSchedule;
import com.example.ums.scheduler.CrawlScheduler;
import com.example.ums.scheduler.FrequencyParser;
import com.example.ums.scheduler.SchedulerProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 调度状态查询（ADM 系统配置的调度视角，只读）。 */
@RestController
@RequestMapping("/api/v1/admin/scheduler")
@RequiredArgsConstructor
public class SchedulerStatusController {

    private final AdminSourceMapper sourceMapper;
    private final CrawlScheduler crawlScheduler;
    private final SchedulerProperties properties;
    private final XxlJobAdminService xxlJobAdminService;

    /** 调度总开关 + 各信源到期状态。 */
    @GetMapping("/status")
    public Map<String, Object> status() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<Map<String, Object>> sources = sourceMapper.selectList(
                        new LambdaQueryWrapper<CpSource>()
                                .orderByAsc(CpSource::getPriority)
                                .orderByAsc(CpSource::getSourceId))
                .stream()
                .map(s -> {
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    m.put("sourceId", s.getSourceId());
                    m.put("crawlEnabled", s.getCrawlEnabled());
                    m.put("crawlFrequency", s.getCrawlFrequency());
                    m.put("frequencyValid", FrequencyParser.isValid(s.getCrawlFrequency()));
                    m.put("intervalHours", FrequencyParser.parse(s.getCrawlFrequency()).toHours());
                    m.put("lastCrawlTime", s.getLastCrawlTime());
                    m.put("crawlStatus", s.getCrawlStatus());
                    m.put("due", Boolean.TRUE.equals(s.getCrawlEnabled())
                            && CrawlScheduler.isDue(s, now));
                    return m;
                })
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("triggerLimit", properties.getTriggerLimit());
        result.put("dueCount", crawlScheduler.dueSources(now).size());
        result.put("sources", sources);
        return result;
    }

    /**
     * A~G 层排程清单 + 对调度中心实际注册情况的对照校验（只读，不写调度中心）。
     *
     * <p>返回声明清单与待修源占位；调度中心可达时额外返回 check（已注册/缺失/cron口径不符）。
     * 调度中心未配置或不可达时降级为「只返回声明清单」，不报错（本地常见）。
     */
    @GetMapping("/plan")
    public Map<String, Object> plan() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("entries", AnalysisCrawlSchedule.ENTRIES);
        result.put("pendingSources", AnalysisCrawlSchedule.PENDING_SOURCES);

        List<XxlJobInfo> registered;
        try {
            XxlJobPage page = xxlJobAdminService.pageList(0, 100, null, -1);
            registered = page.getList() == null ? List.of() : page.getList();
        } catch (Exception e) {
            result.put("adminReachable", false);
            result.put("message", "调度中心未配置或不可达，仅返回声明清单：" + e.getMessage());
            return result;
        }
        result.put("adminReachable", true);
        result.put("check", AnalysisCrawlSchedule.check(AnalysisCrawlSchedule.ENTRIES, registered));
        return result;
    }
}
