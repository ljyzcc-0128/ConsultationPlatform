package com.example.ums.insight.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.ai.model.AiProcessingLog;
import com.example.ums.insight.service.InsightDimensionBriefService;
import com.example.ums.llm.LlmAdapter;
import com.example.ums.llm.LlmOptions;
import com.example.ums.llm.LlmProperties;
import com.example.ums.processing.mapper.InsightDimensionBriefMapper;
import com.example.ums.processing.mapper.IndustryInsightMapper;
import com.example.ums.processing.model.CpIndustryInsight;
import com.example.ums.processing.model.CpInsightDimensionBrief;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 四维度每日综述实现（v2.0 文档 5.2）：取维度内最新事件级 Insight
 * （P1 优先，最多 10 条）作为事实输入，LLM 生成综述段落。
 * 口径纪律：只综述给定事件，不得引入外部事实；量化数字须与事件一致。
 */
@Service
@RequiredArgsConstructor
public class InsightDimensionBriefServiceImpl implements InsightDimensionBriefService {

    private static final Logger log = LoggerFactory.getLogger(InsightDimensionBriefServiceImpl.class);

    /** 维度键 → 名称与分类集合（与前端 constants/insight.ts DIMENSION_CATEGORIES 一致） */
    private static final Map<String, DimensionDef> DIMENSIONS = Map.of(
            "policy", new DimensionDef("政策与合规",
                    List.of("政策与监管", "政策与合规", "电力市场与商业模式")),
            "market", new DimensionDef("市场规模与趋势",
                    List.of("市场规模与趋势", "市场规模与需求")),
            "industry", new DimensionDef("行业与竞品",
                    List.of("竞争格局与供应链", "技术与产品")),
            "project", new DimensionDef("项目与机会", List.of("项目与招投标")));

    /** 参与综述的最大事件数（超出取重要度/日期优先的头部） */
    private static final int MAX_EVENTS = 10;

    private record DimensionDef(String name, List<String> categories) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LlmBrief(String summary) {
    }

    private final IndustryInsightMapper insightMapper;
    private final InsightDimensionBriefMapper briefMapper;
    private final AiLogMapper aiLogMapper;
    private final LlmAdapter llmAdapter;
    private final LlmProperties llmProperties;
    private final ObjectMapper objectMapper;

    @Override
    public int generateAll() {
        LocalDate today = LocalDate.now();
        int success = 0;
        for (Map.Entry<String, DimensionDef> e : DIMENSIONS.entrySet()) {
            try {
                if (generateOne(e.getKey(), e.getValue(), today)) {
                    success++;
                }
            } catch (Exception ex) {
                // 逐维度失败隔离：单维度失败不影响其余维度与主批次结果
                log.warn("维度综述生成失败 dimension={}", e.getKey(), ex);
                recordLog(e.getKey(), "FAILED", null, ex.getMessage());
            }
        }
        return success;
    }

    /** @return true=已生成/已更新；false=该维度暂无可发布情报（跳过） */
    private boolean generateOne(String dimKey, DimensionDef def, LocalDate today) {
        QueryWrapper<CpIndustryInsight> qw = new QueryWrapper<>();
        qw.in("category", def.categories())
                .eq("publish_status", "READY")
                .eq("gen_status", "SUCCESS")
                .orderByAsc("importance")
                .orderByDesc("event_date")
                .last("LIMIT 200");
        List<CpIndustryInsight> all = insightMapper.selectList(qw);
        if (all.isEmpty()) {
            log.info("维度 {} 无可发布情报，跳过综述", def.name());
            return false;
        }

        int p1 = (int) all.stream().filter(i -> "P1".equals(i.getImportance())).count();
        int p2 = (int) all.stream().filter(i -> "P2".equals(i.getImportance())).count();
        int p3 = (int) all.stream().filter(i -> "P3".equals(i.getImportance())).count();

        List<CpIndustryInsight> selected = all.size() > MAX_EVENTS ? all.subList(0, MAX_EVENTS) : all;
        LlmBrief brief = llmAdapter.structured(systemPrompt(def.name()), userPrompt(selected),
                LlmBrief.class, LlmOptions.builder().temperature(0.2).maxTokens(1024).build());
        String content = brief.summary() == null ? null : brief.summary().trim();
        if (content == null || content.isEmpty()) {
            throw new IllegalStateException("LLM 返回综述为空");
        }

        CpInsightDimensionBrief row = new CpInsightDimensionBrief();
        row.setDimension(dimKey);
        row.setBriefDate(today);
        row.setContent(content);
        row.setEventCount(all.size());
        row.setP1Count(p1);
        row.setP2Count(p2);
        row.setP3Count(p3);
        row.setSourceInsights(toJson(selected.stream().map(CpIndustryInsight::getInsightId).toList()));
        row.setAiModel(llmProperties.getModel());

        briefMapper.deleteByKey(dimKey, today);
        briefMapper.insert(row);
        recordLog(dimKey, "SUCCESS", null, null);
        log.info("维度综述完成 {}：事件 {}（P1 {}/P2 {}/P3 {}）", def.name(), all.size(), p1, p2, p3);
        return true;
    }

    @Override
    public CpInsightDimensionBrief latest(String dimension) {
        String key = dimension == null ? "" : dimension.trim().toLowerCase(Locale.ROOT);
        if (!DIMENSIONS.containsKey(key)) {
            throw new IllegalArgumentException("未知维度：" + dimension);
        }
        return briefMapper.selectLatest(key);
    }

    // ---------------- prompt ----------------

    private String systemPrompt(String dimName) {
        return "你是 BESS 储能行业分析师，为平台「分析中心」撰写「" + dimName
                + "」维度每日综述（依据《BESS 行业信息数字化平台规范》与 v2.0 解析文档 5.2 节）。\n"
                + "要求：\n"
                + "1. 只综述用户给定的事件情报列表，严禁引入列表之外的事实、数据或预测；\n"
                + "2. 概括主线（共同主题/方向），逐条点到关键事件（主体+核心事项+关键数字），"
                + "P1 事件须显式突出；\n"
                + "3. 口径纪律：推荐清单≠采购量、订单≠确认交付量、机制电价≠项目收益；"
                + "未披露的参数写「未披露」，不推算；\n"
                + "4. 区分事实与分析：事件转述为事实，可加一句简短的方向性判断；\n"
                + "5. 中文 200~300 字，一段成文，无标题无列表无 markdown；\n"
                + "仅输出 JSON：{\"summary\": \"综述正文\"}";
    }

    private String userPrompt(List<CpIndustryInsight> events) {
        StringBuilder sb = new StringBuilder("事件情报列表（重要度优先）：\n");
        int seq = 1;
        for (CpIndustryInsight i : events) {
            sb.append(seq++).append(". [").append(i.getImportance()).append("] ")
                    .append("[").append(nullSafe(i.getCountry() != null ? i.getCountry() : i.getRegion())).append("] ")
                    .append(nullSafe(i.getTitle()));
            if (i.getSummary() != null && !i.getSummary().isBlank()) {
                sb.append("——").append(truncate(i.getSummary(), 180));
            }
            sb.append("\n");
        }
        sb.append("\n请基于以上事件生成综述。");
        return sb.toString();
    }

    // ---------------- 工具 ----------------

    private String toJson(List<String> ids) {
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (Exception e) {
            return "[]";
        }
    }

    private String nullSafe(String s) {
        return s == null ? "" : s;
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private void recordLog(String dimension, String status, String inputDigest, String error) {
        AiProcessingLog entry = new AiProcessingLog();
        entry.setNewsId("dimension:" + dimension);
        entry.setOperation("dimension_brief");
        entry.setProvider("llm-adapter");
        entry.setModel(llmProperties.getModel());
        entry.setStatus(status);
        entry.setInputDigest(inputDigest);
        entry.setErrorSummary(error);
        aiLogMapper.insert(entry);
    }
}
