package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.ai.model.AiProcessingLog;
import com.example.ums.content.AnalysisInsightProperties;
import com.example.ums.content.dto.AnalysisInsightDto;
import com.example.ums.content.service.AnalysisInsightService;
import com.example.ums.content.service.impl.AnalysisInsightInputBuilder.InsightInput;
import com.example.ums.llm.LlmAdapter;
import com.example.ums.llm.LlmProperties;
import com.example.ums.processing.mapper.AnalysisInsightMapper;
import com.example.ums.processing.mapper.CompetitorMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpAnalysisInsight;
import com.example.ums.processing.model.CpNews;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 卡片级 AI 分析与预测生成实现。
 *
 * <p>查询路径零 LLM：由 {@link AnalysisInsightReaderImpl} 只读；本类仅用于离线生成
 * （XXL-JOB analysisInsightJob / 管理端手动触发）：
 * <ul>
 * <li>基准日 = MAX(cp_news.publish_date)；</li>
 * <li>逐卡片复用页面同口径聚合构建 prompt（{@link AnalysisInsightInputBuilder}）；</li>
 * <li>input_digest 相同且已有 SUCCESS 行 → 缓存跳过（零 token）；</li>
 * <li>LlmAdapter.structured 生成 → 校验 → upsert cp_analysis_insight + 记 ai_processing_log；</li>
 * <li>单卡片失败不中断其余卡片；FAILED 只在无 SUCCESS 行时插入，不覆盖旧内容。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(AnalysisInsightProperties.class)
public class AnalysisInsightServiceImpl implements AnalysisInsightService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisInsightServiceImpl.class);

    /** 卡片契约（顺序即生成顺序） */
    private static final List<String> CARD_KEYS = List.of(
            "market_trend", "market_forecast", "market_kpi_annotation",
            "competitor_landscape");

    /** 企业级研判卡单批上限（近窗口内有动态的企业，按动态条数降序取前 N 家，控制 token 成本） */
    private static final int MAX_COMPANY_CARDS_PER_RUN = 12;

    private static final String OP_INSIGHT = "analysis_insight";
    private static final int ERROR_CHARS = 500;
    private static final int HEADLINE_CHARS = 128;
    private static final int JUDGMENT_CHARS = 255;

    /** LLM 结构化输出契约（OpenAiCompatAdapter 用裸 ObjectMapper，必须容忍未知字段） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record InsightResult(
            String headline,
            String judgment,
            String analysis,
            AnalysisInsightDto.Forecast forecast,
            List<String> drivers,
            List<String> risks,
            List<String> actions,
            List<AnalysisInsightDto.Annotation> annotations) {
    }

    private final AnalysisInsightMapper analysisInsightMapper;
    private final AnalysisInsightInputBuilder inputBuilder;
    private final NewsMapper newsMapper;
    private final CompetitorMapper competitorMapper;
    private final AiLogMapper aiLogMapper;
    private final LlmAdapter llmAdapter;
    private final LlmProperties llmProperties;
    private final AnalysisInsightProperties insightProperties;
    private final ObjectMapper objectMapper;

    /** 生成任务并发防重入（XXL-JOB 与管理端手动触发可能撞车） */
    private final AtomicBoolean generating = new AtomicBoolean(false);

    @Override
    public GenerationReport generateForLatest(boolean force) {
        return runGuarded(force, null);
    }

    @Override
    public GenerationReport generateForCard(String cardKey, boolean force) {
        // 企业级研判卡（competitor_company_{id}）为动态卡片，不在静态 CARD_KEYS 内，按前缀放行
        if (cardKey == null || (!CARD_KEYS.contains(cardKey)
                && !AnalysisInsightInputBuilder.isCompanyCard(cardKey))) {
            return new GenerationReport(null, true, 0, 0, 0, List.of("未知卡片标识：" + cardKey));
        }
        return runGuarded(force, cardKey);
    }

    private GenerationReport runGuarded(boolean force, String onlyCard) {
        if (!generating.compareAndSet(false, true)) {
            return new GenerationReport(null, true, 0, 0, 0, List.of("已有生成任务进行中，本次跳过"));
        }
        try {
            return doGenerate(force, onlyCard);
        } finally {
            generating.set(false);
        }
    }

    private GenerationReport doGenerate(boolean force, String onlyCard) {
        if (!insightProperties.isEnabled()) {
            return skipped("卡片 AI 分析未启用（ums.analysis.insight.enabled=false）");
        }
        if (!llmProperties.isConfigured()) {
            return skipped("LLM 未配置（UMS_LLM_BASE_URL / UMS_LLM_API_KEY / UMS_LLM_MODEL）");
        }
        LocalDate statDate = latestPublishDate();
        if (statDate == null) {
            return skipped("库中无资讯数据");
        }

        List<String> cards = onlyCard != null ? List.of(onlyCard) : CARD_KEYS;
        int generated = 0;
        int cached = 0;
        int failed = 0;
        List<String> messages = new ArrayList<>();
        for (String cardKey : cards) {
            try {
                boolean hit = generateOne(cardKey, statDate, force);
                if (hit) {
                    cached++;
                    messages.add(cardKey + "：输入未变化，缓存命中");
                } else {
                    generated++;
                    messages.add(cardKey + "：已生成");
                }
            } catch (Exception e) {
                failed++;
                String error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                messages.add(cardKey + "：生成失败 - " + error);
                log.warn("卡片 AI 分析生成失败 date={} cardKey={}", statDate, cardKey, e);
                recordLog("FAILED", null, error);
                CpAnalysisInsight existing = analysisInsightMapper.selectByCardDate(cardKey, statDate);
                if (existing == null) {
                    upsert(failedRow(cardKey, statDate, error));
                }
            }
        }

        // 企业级研判卡（competitor_company_{id}）：近窗口内有动态的竞对企业逐家生成，
        // 单企业失败不中断其余企业；仅整批生成时执行（单卡触发不走此分支）
        if (onlyCard == null) {
            LocalDate companyFrom = LocalDate.now().minusDays(resolveWindowDays(
                    insightProperties.getCompetitorRange()));
            List<Long> companyIds = competitorMapper.selectCompetitorIdsWithEventsSince(
                    companyFrom, MAX_COMPANY_CARDS_PER_RUN);
            for (Long companyId : companyIds) {
                String cardKey = AnalysisInsightInputBuilder.CARD_COMPANY_PREFIX + companyId;
                try {
                    boolean hit = generateOne(cardKey, statDate, force);
                    if (hit) {
                        cached++;
                        messages.add(cardKey + "：输入未变化，缓存命中");
                    } else {
                        generated++;
                        messages.add(cardKey + "：已生成");
                    }
                } catch (Exception e) {
                    failed++;
                    String error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    messages.add(cardKey + "：生成失败 - " + error);
                    log.warn("企业 AI 研判生成失败 date={} cardKey={}", statDate, cardKey, e);
                    recordLog("FAILED", null, error);
                    CpAnalysisInsight existing = analysisInsightMapper.selectByCardDate(cardKey, statDate);
                    if (existing == null) {
                        upsert(failedRow(cardKey, statDate, error));
                    }
                }
            }
        }

        log.info("卡片 AI 分析完成 date={} force={} onlyCard={} generated={} cached={} failed={}",
                statDate, force, onlyCard, generated, cached, failed);
        return new GenerationReport(statDate, false, generated, cached, failed, messages);
    }

    /** 窗口字符串（1d/7d/30d/90d）→ 天数（非法回退 30） */
    private static int resolveWindowDays(String range) {
        if (range == null) {
            return 30;
        }
        return switch (range) {
            case "1d" -> 1;
            case "7d" -> 7;
            case "90d" -> 90;
            default -> 30;
        };
    }

    /** 单卡片：缓存判据 → LLM 生成 → 校验 → upsert SUCCESS + 记日志。返回是否缓存命中 */
    private boolean generateOne(String cardKey, LocalDate statDate, boolean force) {
        InsightInput input = inputBuilder.build(cardKey, statDate);
        CpAnalysisInsight existing = analysisInsightMapper.selectByCardDate(cardKey, statDate);
        if (!force && existing != null && "SUCCESS".equals(existing.getStatus())
                && input.digest().equals(existing.getInputDigest())) {
            return true;
        }

        InsightResult result = llmAdapter.structured(input.systemPrompt(), input.userPrompt(),
                InsightResult.class);
        String headline = trim(result.headline());
        String judgment = trim(result.judgment());
        String analysis = trim(result.analysis());
        List<String> drivers = clamp(result.drivers());
        List<String> risks = clamp(result.risks());
        List<String> actions = clamp(result.actions());
        List<AnalysisInsightDto.Annotation> annotations = clampAnnotations(result.annotations());
        AnalysisInsightDto.Forecast forecast = result.forecast();
        validate(cardKey, headline, analysis, forecast, annotations);

        CpAnalysisInsight row = new CpAnalysisInsight();
        row.setCardKey(cardKey);
        row.setStatDate(statDate);
        row.setHeadline(truncate(headline, HEADLINE_CHARS));
        row.setJudgment(judgment.isEmpty() ? null : truncate(judgment, JUDGMENT_CHARS));
        row.setAnalysis(analysis);
        row.setForecastJson(forecast == null ? null : toJson(forecast));
        row.setDriversJson(toJson(drivers));
        row.setRisksJson(toJson(risks));
        row.setActionsJson(toJson(actions));
        row.setAnnotationsJson(annotations.isEmpty() ? null : toJson(annotations));
        row.setInputDigest(input.digest());
        row.setAiModel(llmProperties.getModel());
        row.setStatus("SUCCESS");
        row.setGeneratedAt(LocalDateTime.now());
        upsert(row);
        recordLog("SUCCESS", null, null);
        return false;
    }

    /** 输出校验：headline/analysis 必填；预测卡要求 forecast；标注卡要求 annotations */
    private void validate(String cardKey, String headline, String analysis,
                          AnalysisInsightDto.Forecast forecast,
                          List<AnalysisInsightDto.Annotation> annotations) {
        if (headline.isBlank() || analysis.isBlank()) {
            throw new IllegalStateException("LLM 输出不完整（headline/analysis 存在空值），拒绝落库");
        }
        if ("market_forecast".equals(cardKey)
                && (forecast == null || forecast.items() == null || forecast.items().isEmpty())) {
            throw new IllegalStateException("市场规模预测卡缺少 forecast.items，拒绝落库");
        }
        if (cardKey.endsWith("_annotation") && annotations.isEmpty()) {
            throw new IllegalStateException("口径标注卡缺少 annotations，拒绝落库");
        }
    }

    private LocalDate latestPublishDate() {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.select(CpNews::getPublishDate)
          .isNotNull(CpNews::getPublishDate)
          .orderByDesc(CpNews::getPublishDate)
          .last("LIMIT 1");
        CpNews latest = newsMapper.selectOne(qw);
        return latest != null ? latest.getPublishDate() : null;
    }

    private void upsert(CpAnalysisInsight row) {
        analysisInsightMapper.upsert(row);
    }

    private CpAnalysisInsight failedRow(String cardKey, LocalDate statDate, String error) {
        CpAnalysisInsight row = new CpAnalysisInsight();
        row.setCardKey(cardKey);
        row.setStatDate(statDate);
        row.setStatus("FAILED");
        row.setAiModel(llmProperties.getModel());
        row.setErrorSummary(truncate(error, ERROR_CHARS));
        return row;
    }

    /** 记 ai_processing_log（newsId 空，卡片级调用） */
    private void recordLog(String status, Integer latencyMs, String error) {
        AiProcessingLog entry = new AiProcessingLog();
        entry.setNewsId(null);
        entry.setOperation(OP_INSIGHT);
        entry.setProvider("llm-adapter");
        entry.setModel(llmProperties.getModel());
        entry.setStatus(status);
        entry.setLatencyMs(latencyMs);
        entry.setErrorSummary(truncate(error, ERROR_CHARS));
        aiLogMapper.insert(entry);
    }

    // ---------------- 工具 ----------------

    private List<String> clamp(List<String> list) {
        if (list == null) {
            return List.of();
        }
        return list.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .limit(insightProperties.getMaxListItems())
                .toList();
    }

    private List<AnalysisInsightDto.Annotation> clampAnnotations(
            List<AnalysisInsightDto.Annotation> list) {
        if (list == null) {
            return List.of();
        }
        return list.stream()
                .filter(a -> a != null && a.key() != null && !a.key().isBlank())
                .limit(insightProperties.getMaxListItems())
                .toList();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("AI 分析结果序列化失败", e);
        }
    }

    private GenerationReport skipped(String reason) {
        return new GenerationReport(null, true, 0, 0, 0, List.of(reason));
    }

    private String trim(String s) {
        return s != null ? s.trim() : "";
    }

    private String truncate(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) : s;
    }
}
