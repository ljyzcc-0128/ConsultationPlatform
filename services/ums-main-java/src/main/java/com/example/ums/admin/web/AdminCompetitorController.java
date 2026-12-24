package com.example.ums.admin.web;

import com.example.ums.content.service.impl.CompetitorQueryServiceImpl;
import com.example.ums.processing.mapper.CompetitorMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 关注企业主档管理接口（竞品页「管理关注企业」抽屉的后台闭环）。
 *
 * <p>能力：主档列表（含别名/备注/位次/动态总数）、新增、编辑、删除（有动态数据的企业
 * 不可删，避免事件悬空）、批量导入（文本粘贴，按 uk_name 幂等：新企业插入、已存在企业
 * 合并别名与细分覆盖）。权限：/api/v1/admin/** → ADMIN（SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/admin/analysis/competitors")
@RequiredArgsConstructor
@Slf4j
public class AdminCompetitorController {

    /** 合法细分市场（与 AI 抽取管道口径一致） */
    private static final Set<String> SEGMENTS = Set.of("大储", "工商储", "户储");
    /** 合法跟踪状态 */
    private static final Set<String> STATUSES = Set.of("ACTIVE", "PAUSED");
    /** 单企业别名上限（与 AI 别名自动学习口径一致） */
    private static final int MAX_ALIASES = 10;

    private final CompetitorMapper competitorMapper;
    private final ObjectMapper objectMapper;

    /** 新增/编辑请求体（logoUrl/note 可空；segments/aliases 为字符串数组） */
    public record CompetitorUpsert(
            String name,
            String logoUrl,
            Boolean isKey,
            List<String> segments,
            List<String> aliases,
            String status,
            String note) {
    }

    /** 主档列表：全部企业（含 PAUSED）+ 历史动态总数 + 区域竞品位次（按名称/别名匹配） */
    @GetMapping
    public Map<String, Object> list() {
        List<Map<String, Object>> rows = competitorMapper.selectCompetitorsAdmin();
        Map<Long, Long> eventCounts = new HashMap<>();
        for (Map<String, Object> row : competitorMapper.selectEventCountAll()) {
            eventCounts.put(((Number) row.get("competitorId")).longValue(),
                    ((Number) row.get("cnt")).longValue());
        }
        List<Map<String, Object>> allRanks = competitorMapper.selectRegionBrandRanks();

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            List<String> aliases = parseStringArray(row.get("aliases"));
            item.put("aliases", aliases);
            item.put("segments", parseStringArray(row.get("segments")));
            item.put("eventCount", eventCounts.getOrDefault(
                    ((Number) row.get("id")).longValue(), 0L));
            item.put("regionRanks", CompetitorQueryServiceImpl.matchRegionRanks(
                    (String) row.get("name"), aliases, allRanks));
            result.add(item);
        }
        return Map.of("list", result);
    }

    /** 新增关注企业（名称唯一；细分/别名/备注可空） */
    @PostMapping
    public Map<String, Object> create(@RequestBody CompetitorUpsert body) {
        String name = trimName(body);
        if (name == null) {
            return Map.of("success", false, "message", "企业名称不能为空（≤64 字）");
        }
        if (competitorMapper.selectCompetitorByName(name) != null) {
            return Map.of("success", false, "message", "企业已存在：" + name);
        }
        competitorMapper.insertCompetitor(name, blankOrNull(body.logoUrl()),
                body.isKey() == null || body.isKey(),
                toJsonArray(validSegments(body.segments())),
                normalizeStatus(body.status()), "后台维护", blankOrNull(body.note()));
        log.info("管理端新增关注企业 name={}", name);
        return Map.of("success", true, "message", "已新增：" + name);
    }

    /** 编辑关注企业主档（含别名全量覆盖：管理端可增删 AI 自动学习项） */
    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody CompetitorUpsert body) {
        String name = trimName(body);
        if (name == null) {
            return Map.of("success", false, "message", "企业名称不能为空（≤64 字）");
        }
        Map<String, Object> existing = competitorMapper.selectCompetitorByName(name);
        if (existing != null && ((Number) existing.get("id")).longValue() != id) {
            return Map.of("success", false, "message", "名称已被其他企业占用：" + name);
        }
        List<String> aliases = validAliases(body.aliases());
        competitorMapper.updateCompetitor(id, name, blankOrNull(body.logoUrl()),
                body.isKey() == null || body.isKey(),
                toJsonArray(validSegments(body.segments())),
                normalizeStatus(body.status()), toJsonArray(aliases),
                blankOrNull(body.note()));
        log.info("管理端编辑关注企业 id={} name={}", id, name);
        return Map.of("success", true, "message", "已保存：" + name);
    }

    /** 删除关注企业（有动态数据的企业不可删，避免竞对事件悬空；建议改 PAUSED 停用） */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable long id) {
        long eventCount = competitorMapper.countEventsByCompetitor(id);
        if (eventCount > 0) {
            return Map.of("success", false, "message",
                    "该企业已有 " + eventCount + " 条动态数据，不能删除；如需停止跟踪请将状态改为「暂停跟踪」");
        }
        int deleted = competitorMapper.deleteCompetitor(id);
        log.info("管理端删除关注企业 id={} deleted={}", id, deleted);
        return Map.of("success", deleted > 0, "message", deleted > 0 ? "已删除" : "企业不存在");
    }

    /**
     * 批量导入（文本粘贴，幂等）：每行一个企业，格式
     * {@code 企业名|细分1/细分2|别名1、别名2}（细分与别名词段可省略）。
     * 已存在企业：合并别名（去重、上限 10）与细分覆盖；新企业：插入主档。
     */
    @PostMapping("/import")
    public Map<String, Object> importText(@RequestBody Map<String, String> body) {
        String text = body.getOrDefault("text", "");
        int inserted = 0;
        int merged = 0;
        int invalid = 0;
        List<String> messages = new ArrayList<>();
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\|");
            String name = parts.length > 0 ? parts[0].trim() : "";
            if (name.isEmpty() || name.length() > 64) {
                invalid++;
                messages.add("无效行（名称为空或超长）：" + line);
                continue;
            }
            List<String> segments = new ArrayList<>();
            if (parts.length > 1) {
                for (String s : parts[1].split("[/,、]")) {
                    String seg = s.trim();
                    if (SEGMENTS.contains(seg)) {
                        segments.add(seg);
                    }
                }
            }
            List<String> newAliases = new ArrayList<>();
            if (parts.length > 2) {
                for (String a : parts[2].split("[、,，]")) {
                    String alias = a.trim();
                    if (!alias.isEmpty() && alias.length() <= 32) {
                        newAliases.add(alias);
                    }
                }
            }
            Map<String, Object> existing = competitorMapper.selectCompetitorByName(name);
            if (existing == null) {
                competitorMapper.insertCompetitor(name, null, true,
                        toJsonArray(segments), "ACTIVE", "批量导入", null);
                inserted++;
                continue;
            }
            // 幂等合并：已存在企业并入别名与细分（不改 is_key/status 等人工口径）
            long id = ((Number) existing.get("id")).longValue();
            List<String> aliases = mergeAliases(parseStringArray(existing.get("aliases")), newAliases);
            List<String> mergedSegments = mergeSegments(
                    parseStringArray(existing.get("segments")), segments);
            boolean aliasChanged = !aliases.equals(parseStringArray(existing.get("aliases")));
            boolean segmentChanged = !mergedSegments.equals(parseStringArray(existing.get("segments")));
            if (aliasChanged) {
                competitorMapper.updateAliases(id, toJsonArray(aliases));
            }
            if (segmentChanged) {
                competitorMapper.updateSegments(id, toJsonArray(mergedSegments));
            }
            merged++;
        }
        log.info("管理端批量导入关注企业 inserted={} merged={} invalid={}", inserted, merged, invalid);
        return Map.of("success", true, "inserted", inserted, "merged", merged,
                "invalid", invalid, "messages", messages);
    }

    // ---------------- 校验与工具 ----------------

    /** 名称规整（去空白、限长 64；非法返回 null） */
    private static String trimName(CompetitorUpsert body) {
        String name = body.name() == null ? "" : body.name().trim();
        return name.isEmpty() || name.length() > 64 ? null : name;
    }

    /** 状态归一（空/非法回退 ACTIVE） */
    private static String normalizeStatus(String status) {
        return status != null && STATUSES.contains(status.trim()) ? status.trim() : "ACTIVE";
    }

    /** 细分过滤（仅保留合法值并去重） */
    private static List<String> validSegments(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        Set<String> seen = new HashSet<>();
        List<String> result = new ArrayList<>();
        for (String s : raw) {
            String seg = s == null ? "" : s.trim();
            if (SEGMENTS.contains(seg) && seen.add(seg)) {
                result.add(seg);
            }
        }
        return result;
    }

    /** 别名规整（去空白、限长 32、上限 10、去重） */
    private static List<String> validAliases(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        Set<String> seen = new HashSet<>();
        List<String> result = new ArrayList<>();
        for (String a : raw) {
            String alias = a == null ? "" : a.trim();
            if (alias.isEmpty() || alias.length() > 32) {
                continue;
            }
            if (seen.add(alias.toLowerCase()) && result.size() < MAX_ALIASES) {
                result.add(alias);
            }
        }
        return result;
    }

    /** 别名合并（既有 + 新增，大小写不敏感去重，上限 10） */
    private static List<String> mergeAliases(List<String> existing, List<String> added) {
        List<String> all = new ArrayList<>(existing);
        all.addAll(added);
        return validAliases(all);
    }

    /** 细分合并（既有 + 新增，去重保序：大储/工商储/户储按输入顺序） */
    private static List<String> mergeSegments(List<String> existing, List<String> added) {
        Set<String> seen = new HashSet<>();
        List<String> result = new ArrayList<>();
        for (String s : existing) {
            if (SEGMENTS.contains(s) && seen.add(s)) {
                result.add(s);
            }
        }
        for (String s : added) {
            if (SEGMENTS.contains(s) && seen.add(s)) {
                result.add(s);
            }
        }
        return result;
    }

    /** JSON 字符串数组解析为 List<String>（非法/为空返回空列表） */
    private List<String> parseStringArray(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (raw instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object o : list) {
                if (o != null && !o.toString().isBlank()) {
                    out.add(o.toString().trim());
                }
            }
            return out;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return List.of();
        }
        try {
            List<?> parsed = objectMapper.readValue(s, List.class);
            List<String> out = new ArrayList<>();
            for (Object o : parsed) {
                if (o != null && !o.toString().isBlank()) {
                    out.add(o.toString().trim());
                }
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** List → JSON 数组字符串（objectMapper 序列化，含转义） */
    private String toJsonArray(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception e) {
            return "[]";
        }
    }

    /** 空串归一为 null（可选文本列不落空串） */
    private static String blankOrNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
