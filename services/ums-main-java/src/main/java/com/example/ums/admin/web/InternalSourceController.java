package com.example.ums.admin.web;

import com.example.ums.admin.mapper.AdminSourceMapper;
import com.example.ums.admin.model.CpSource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 爬虫取源配置内部接口（设计契约：sources 配置存在 Java 侧 MySQL，爬虫通过
 * GET /internal/sources/{source_code} 获取，抓取配置（selectors YAML）仍在爬虫本地）。
 * 与爬虫 /internal/trigger 同级，一期内网信任不鉴权（SecurityConfig permitAll）。
 * 响应为爬虫配置词汇的 snake_case 键；远端非空字段覆盖爬虫本地 YAML 同名键（runner.py 合并）。
 */
@RestController
@RequestMapping("/internal/sources")
public class InternalSourceController {

    private final AdminSourceMapper mapper;

    public InternalSourceController(AdminSourceMapper mapper) {
        this.mapper = mapper;
    }

    @GetMapping("/{sourceCode}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String sourceCode) {
        CpSource s = mapper.selectById(sourceCode);
        if (s == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("source_code", s.getSourceId());
        cfg.put("source_name", s.getSourceName());
        cfg.put("entry_url", s.getEntryUrl());
        cfg.put("pagination", s.getPagination());
        cfg.put("fetch_detail", s.getFetchDetail());
        cfg.put("date_filter", s.getDateFilter());
        cfg.put("language", s.getLanguage());
        return ResponseEntity.ok(cfg);
    }
}
