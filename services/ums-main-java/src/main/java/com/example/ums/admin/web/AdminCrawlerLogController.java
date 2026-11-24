package com.example.ums.admin.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.admin.mapper.CrawlerLogMapper;
import com.example.ums.admin.model.CpCrawlerLog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

import java.util.List;

/** 爬虫任务日志查询接口（管理后台「爬虫日志」页，替代原死信队列管理 ADM-002/004）。 */
@RestController
@RequestMapping("/api/v1/admin/crawler-logs")
@RequiredArgsConstructor
public class AdminCrawlerLogController {

    private static final int MAX_LIMIT = 200;

    private final CrawlerLogMapper crawlerLogMapper;

    /** 最近采集任务列表：可按信源编码 / 状态（SUCCESS/PARTIAL/FAILED）过滤。 */
    @GetMapping
    public List<CpCrawlerLog> list(@RequestParam(required = false) String sourceCode,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(defaultValue = "100") int limit) {
        LambdaQueryWrapper<CpCrawlerLog> wrapper = new LambdaQueryWrapper<CpCrawlerLog>()
                .orderByDesc(CpCrawlerLog::getId)
                .last("LIMIT " + Math.min(Math.max(limit, 1), MAX_LIMIT));
        if (sourceCode != null && !sourceCode.isBlank()) {
            wrapper.eq(CpCrawlerLog::getSourceCode, sourceCode.trim());
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(CpCrawlerLog::getStatus, status.trim());
        }
        return crawlerLogMapper.selectList(wrapper);
    }
}
