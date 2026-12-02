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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 四维度每日分析实现（v2.0 文档 5.2）：取该维度当日事件级 Insight
 * （P1 优先，最多 10 条）作为事实输入，由 LLM 输出 Daily Intelligence Brief：
 * 识别实质变化、建立关联、说明对 BESS 的影响机制（Markdown 结构）。
 * 口径纪律：只分析给定事件，不得引入外部事实。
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

    /** 参与分析的最大事件数（超出取重要度/日期优先的头部） */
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
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public int generateAll(LocalDate briefDate) {
        LocalDate today = briefDate != null ? briefDate : LocalDate.now();
        int success = 0;
        for (Map.Entry<String, DimensionDef> e : DIMENSIONS.entrySet()) {
            try {
                if (generateOne(e.getKey(), e.getValue(), today)) {
                    success++;
                }
            } catch (Exception ex) {
                // 逐维度失败隔离：单维度失败不影响其余维度与主批次结果
                log.warn("维度分析生成失败 dimension={} briefDate={}", e.getKey(), today, ex);
                recordLog(e.getKey(), "FAILED", null, ex.getMessage());
            }
        }
        return success;
    }

    /** @return true=已生成/已更新；false=该维度当日无可发布情报（跳过） */
    private boolean generateOne(String dimKey, DimensionDef def, LocalDate today) {
        QueryWrapper<CpIndustryInsight> qw = new QueryWrapper<>();
        qw.in("category", def.categories())
                .eq("publish_status", "READY")
                .eq("gen_status", "SUCCESS")
                // 仅当日事件（事件日期缺失回退发布日期），保证「每日分析」与前端当日数据口径一致
                .apply("COALESCE(event_date, publication_date) = {0}", today)
                .orderByAsc("importance")
                .orderByDesc("event_date")
                .last("LIMIT 200");
        List<CpIndustryInsight> all = insightMapper.selectList(qw);
        if (all.isEmpty()) {
            log.info("维度 {} 当日无可发布情报，跳过分析生成", def.name());
            return false;
        }

        int p1 = (int) all.stream().filter(i -> "P1".equals(i.getImportance())).count();
        int p2 = (int) all.stream().filter(i -> "P2".equals(i.getImportance())).count();
        int p3 = (int) all.stream().filter(i -> "P3".equals(i.getImportance())).count();

        List<CpIndustryInsight> selected = all.size() > MAX_EVENTS ? all.subList(0, MAX_EVENTS) : all;
        LlmBrief brief = llmAdapter.structured(systemPrompt(def.name()), userPrompt(def.name(), all.size(), p1, p2, p3, selected),
                LlmBrief.class, LlmOptions.builder().temperature(0.2).maxTokens(2048).build());
        String content = brief.summary() == null ? null : brief.summary().trim();
        if (content == null || content.isEmpty()) {
            throw new IllegalStateException("LLM 返回分析为空");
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

        // 先删后插必须原子（防重跑双写）：编程式事务只包写段，
        // 避免把耗时的 LLM 调用圈进数据库事务（长事务占用连接）
        transactionTemplate.executeWithoutResult(status -> {
            briefMapper.deleteByKey(dimKey, today);
            briefMapper.insert(row);
        });
        recordLog(dimKey, "SUCCESS", null, null);
        log.info("维度每日分析完成 {}：当日事件 {}（P1 {}/P2 {}/P3 {}）",
                def.name(), all.size(), p1, p2, p3);
        return true;
    }

    @Override
    public CpInsightDimensionBrief latest(String dimension, LocalDate date) {
        String key = dimension == null ? "" : dimension.trim().toLowerCase(Locale.ROOT);
        if (!DIMENSIONS.containsKey(key)) {
            throw new IllegalArgumentException("未知维度：" + dimension);
        }
        return date != null ? briefMapper.selectByDate(key, date) : briefMapper.selectLatest(key);
    }

    // ---------------- prompt ----------------

    private String systemPrompt(String dimName) {
        return """
                你是 BESS（电池储能系统）行业情报分析师，负责生成「%s」维度的 Daily Intelligence Brief。
                任务不是复述新闻，而是解释信号：从当日多条事件中识别实质变化、建立关联、判断影响、给出待观察项。
                核心定位：Do not summarize the news. Interpret the signals.
                分析层次（依次思考，按下方结构输出）：
                1. Signal：区分实质变化（政策出台/规则修改/项目落地/招标启动/价格机制变化/监管态度改变）与常规动态；
                2. Connection：只连接有实质共性的变化（共性、因果、政策与市场互动），不因同属储能而归为一类；
                3. Implication：说明对 BESS 商业逻辑的影响机制（收益结构、项目经济性、投资风险、市场准入、需求规模、竞争格局、供应链）；
                4. Outlook：未决事项、下一验证节点、需继续追踪的信号。

                输出结构（Markdown，正文 500–700 字，仅以下三节）：
                ## 今日核心观点（Takeaway）
                1–2 句，占约 30%% 篇幅权重，只看这段也能理解今天最重要的变化。
                ## Key Signals
                说明多个事件共同指向什么，或明确说明“今日事件之间无实质共性”。占约 30%%。
                ## 对BESS的影响（Implications）
                按影响机制分点，每点标明影响对象（开发商/投资者/系统集成/PCS/电池/EPC/运营商/交易商等）与影响环节；每点回答“影响谁+通过什么机制”。占约 40%%。

                硬性边界（违反即失败）：
                1. 禁止逐条复述事件，不得出现“事件A……事件B……”式新闻摘要罗列；
                2. 事件数量多不等于趋势，3 条同类事件须说明共性依据；
                3. 禁止跨区域强行归纳：机制类型同构 + 时间窗口重叠 + 影响路径可比才可合并，否则分开表述或标注“可比较性：低”；
                4. 区分事实与推测：“数据显示/事件表明”与“推测/可能”分开写，推测须标注置信度（高/中/低）及依据；
                5. 不为填满结构制造观点；若当日无显著趋势变化，直接写“今日无显著行业趋势变化，值得关注的是以下N条动态”，降级为动态清单（每条含区域、事件ID、一句话事实、为何值得记录）；
                6. 必须保留反向信号与不确定性，存在矛盾证据须明确写出，不得只选取支持单一结论的事件；
                7. 禁止“利好/利空/重大突破”等空泛判断，必须替换为具体影响机制；
                8. 所有判断须基于给定事件，不得引入列表之外的事实、数据或预测；
                9. 不预测未来；
                10. 中文简洁，不用“显著”“大幅”等模糊词（降级句式除外），用具体幅度或事实替代。

                口径纪律：推荐清单≠采购量、订单≠确认交付量、机制电价≠项目收益；未披露参数写“未披露”，不推算。
                仅输出 JSON：{"summary": "Markdown 正文"}
                """.formatted(dimName);
    }

    private String userPrompt(String dimName, int total, int p1, int p2, int p3, List<CpIndustryInsight> events) {
        StringBuilder sb = new StringBuilder();
        sb.append("分析维度：").append(dimName).append("\n");
        sb.append("事件总数：").append(total)
                .append("（P1 ").append(p1).append(" / P2 ").append(p2).append(" / P3 ").append(p3).append("）\n");
        sb.append("事件情报列表（重要度优先，参与分析 ").append(events.size()).append(" 条）：\n");
        int seq = 1;
        for (CpIndustryInsight i : events) {
            String region = i.getCountry() != null && !i.getCountry().isBlank() ? i.getCountry() : i.getRegion();
            String date = i.getEventDate() != null ? i.getEventDate().toString()
                    : (i.getPublicationDate() != null ? i.getPublicationDate().toString() : "");
            sb.append(seq++).append(". [").append(nullSafe(i.getInsightId())).append("] ")
                    .append("[").append(nullSafe(i.getImportance())).append("] ")
                    .append("[").append(nullSafe(region)).append("] ")
                    .append("[").append(nullSafe(i.getCategory())).append("] ")
                    .append("[").append(date).append("] ")
                    .append(nullSafe(i.getTitle()));
            if (i.getSummary() != null && !i.getSummary().isBlank()) {
                sb.append("——").append(truncate(i.getSummary(), 220));
            }
            if (i.getSources() != null && !i.getSources().isBlank()) {
                sb.append("｜来源：").append(truncate(i.getSources(), 120));
            }
            sb.append("\n");
        }
        sb.append("\n请按系统要求输出 Markdown 分析正文。");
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
