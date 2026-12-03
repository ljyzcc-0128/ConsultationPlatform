package com.example.ums.ai.service.impl;

import com.example.ums.ai.AIProcessingService;
import com.example.ums.ai.dto.AnalysisResult;
import com.example.ums.ai.dto.ClassificationResult;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.ai.model.AiProcessingLog;
import com.example.ums.ai.service.AiEnrichService;
import com.example.ums.common.util.UrlHashCalculator;
import com.example.ums.content.service.CompetitorEventTrigger;
import com.example.ums.content.service.DimensionBriefTrigger;
import com.example.ums.dedup.service.DuplicationService;
import com.example.ums.processing.mapper.NewsAnalysisMapper;
import com.example.ums.processing.mapper.NewsContentMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsAnalysis;
import com.example.ums.processing.model.CpNewsContent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 加工编排实现（实现指南 2.1 步骤 4，原 MQ 消费链路已改为进程内异步调用）。
 *
 * 失败语义（AI-004：AI 故障不阻断采集——采集入库已前置完成，本层失败不影响数据落库）：
 * - AI 未配置 / 正文为空 → 记 SKIPPED 日志，正常返回
 * - summarize 失败 → 抛异常（异步执行器记录日志，可经补加工接口回填）
 * - classify / analyze 失败 → 记 FAILED 日志，降级继续（分类与分析非关键，可后续补）
 *
 * 幂等（管理端补加工场景）：summary/category/analysis 已存在的步骤跳过，不重复消耗 tokens。
 */
@Service
@RequiredArgsConstructor
public class AiEnrichServiceImpl implements AiEnrichService {

    private static final Logger log = LoggerFactory.getLogger(AiEnrichServiceImpl.class);

    private final NewsMapper newsMapper;
    private final NewsContentMapper newsContentMapper;
    private final NewsAnalysisMapper newsAnalysisMapper;
    private final AiLogMapper aiLogMapper;
    private final AIProcessingService aiService;
    private final DuplicationService duplicationService;
    private final DimensionBriefTrigger dimensionBriefTrigger;
    private final CompetitorEventTrigger competitorEventTrigger;
    private final ObjectMapper objectMapper;

    @Override
    public void enrich(String articleId) {
        CpNews news = newsMapper.selectById(articleId);
        if (news == null) {
            throw new IllegalArgumentException("资讯不存在: " + articleId);
        }
        CpNewsContent content = newsContentMapper.selectById(articleId);
        String body = content != null ? content.getBody() : null;

        if (!aiService.isConfigured()) {
            record(articleId, "summarize", "SKIPPED", null, null, "AI 未配置（UMS_AI_API_KEY 为空）");
            log.info("AI 未配置，跳过加工 articleId={}", articleId);
            return;
        }
        if (body == null || body.isBlank()) {
            record(articleId, "summarize", "SKIPPED", null, null, "正文为空");
            log.info("正文为空，跳过加工 articleId={}", articleId);
            return;
        }

        // 已有 summary/category/analysis 的步骤跳过（回填场景幂等）
        boolean needSummary = news.getSummary() == null || news.getSummary().isBlank();
        boolean needCategory = news.getCategory() == null || news.getCategory().isBlank();
        CpNewsAnalysis existingAnalysis = newsAnalysisMapper.selectById(articleId);
        // 分析行存在但缺区域 → 补分析（region 为空视为旧版本未产出，回填幂等判据）
        boolean needAnalysis = existingAnalysis == null
                || existingAnalysis.getRegion() == null;
        if (!needSummary && !needCategory && !needAnalysis) {
            log.info("AI 加工字段已齐全，跳过 articleId={}", articleId);
            return;
        }

        String input = news.getTitle() + "\n\n" + body;
        String inputDigest = UrlHashCalculator.sha256Hex(input);

        // 1. 摘要（核心加工，失败抛异常走重试；已有摘要不重复生成）
        String summary = news.getSummary();
        if (needSummary) {
            long t0 = System.currentTimeMillis();
            try {
                summary = aiService.summarize(input, "zh-CN");
            } catch (Exception e) {
                record(articleId, "summarize", "FAILED",
                        (int) (System.currentTimeMillis() - t0), inputDigest, e.getMessage());
                throw e;
            }
            record(articleId, "summarize", "SUCCESS",
                    (int) (System.currentTimeMillis() - t0), inputDigest, null);
        }

        // 2. 分类（非关键，失败降级继续；已有分类不重复生成）
        List<String> categories = List.of();
        boolean classifyOk = false;
        if (needCategory) {
            long t1 = System.currentTimeMillis();
            try {
                ClassificationResult result = aiService.classify(input);
                categories = result.categories();
                classifyOk = !categories.isEmpty();
                record(articleId, "classify", "SUCCESS",
                        (int) (System.currentTimeMillis() - t1), inputDigest, null);
            } catch (Exception e) {
                record(articleId, "classify", "FAILED",
                        (int) (System.currentTimeMillis() - t1), inputDigest, e.getMessage());
                log.warn("分类失败，降级继续 articleId={}", articleId, e);
            }
        } else {
            classifyOk = true;
        }

        // 3. 回写（updateById NOT_NULL 策略：只更新 AI 字段，不动采集字段）
        if (needSummary) {
            CpNews update = new CpNews();
            update.setArticleId(articleId);
            update.setSummary(summary);
            if (classifyOk && !categories.isEmpty()) {
                update.setCategory(toJson(categories));
            }
            newsMapper.updateById(update);
        }

        // 4. AI 分析（写 cp_news_analysis，v2 结构：region/dimension/coreViews/impact/opportunity，失败降级不阻断）
        boolean analysisOk = false;
        if (needAnalysis) {
            long t2 = System.currentTimeMillis();
            try {
                AnalysisResult analysis = analyze(input);
                boolean isUpdate = existingAnalysis != null;
                CpNewsAnalysis row = isUpdate ? existingAnalysis : new CpNewsAnalysis();
                row.setNewsId(articleId);
                row.setRegion(analysis.region());
                row.setDimension(analysis.dimension());
                // 核心观点写 '[]' 而非 NULL：NULL 表示"尚未分析"，'[]' 表示"已分析但无要点"（回填幂等判据）
                row.setCoreViews(analysis.coreViews() != null
                        ? toJson(analysis.coreViews()) : "[]");
                row.setImpact(analysis.impact());
                row.setOpportunity(analysis.opportunity());
                row.setPolicyPoints(analysis.policyPoints());
                row.setIndustryImpact(analysis.industryImpact());
                row.setCompanySuggestions(analysis.companySuggestions());
                row.setImportanceScore(analysis.importanceScore());
                row.setAiModel(aiService.modelName());
                LocalDateTime now = LocalDateTime.now();
                row.setUpdatedAt(now);
                if (isUpdate) {
                    newsAnalysisMapper.updateById(row);
                } else {
                    row.setCreatedAt(now);
                    newsAnalysisMapper.insert(row);
                }
                analysisOk = true;
                record(articleId, "analyze", "SUCCESS",
                        (int) (System.currentTimeMillis() - t2), inputDigest, null);
                // 分析落库成功 → 事件驱动刷新分析中心综述（综述依赖 cp_news_analysis，此为输入就绪点）
                try {
                    dimensionBriefTrigger.triggerAfterChange("analysis-written");
                } catch (Exception ex) {
                    log.warn("触发综述刷新失败 articleId={}", articleId, ex);
                }
                // AI 摘要就绪 → 事件驱动竞对事件抽取（按 news_id 幂等，重复触发零 token）
                try {
                    competitorEventTrigger.triggerAfterChange("analysis-written");
                } catch (Exception ex) {
                    log.warn("触发竞对事件抽取失败 articleId={}", articleId, ex);
                }
            } catch (Exception e) {
                record(articleId, "analyze", "FAILED",
                        (int) (System.currentTimeMillis() - t2), inputDigest, e.getMessage());
                log.warn("AI 分析失败，降级继续 articleId={}", articleId, e);
            }
        }

        // 5. 去重聚（原经 content.processed MQ 异步，现进程内直接调用；失败不影响加工结果）
        List<String> generated = new ArrayList<>();
        if (needSummary) {
            generated.add("summary");
        }
        if (needSummary && classifyOk && !categories.isEmpty()) {
            generated.add("category");
        }
        if (analysisOk) {
            generated.add("analysis");
        }
        try {
            duplicationService.aggregate(articleId);
        } catch (Exception e) {
            log.warn("去重聚失败 articleId={}", articleId, e);
        }
        log.info("AI 加工完成 articleId={} provider={} model={} fields={}",
                articleId, aiService.providerName(), aiService.modelName(), generated);
    }

    /**
     * AI 分析 v2：区域×维度结构化输出，JSON 解析容错（截取首个 { 到末个 } 之间的内容）。
     */
    private AnalysisResult analyze(String input) throws Exception {
        String systemPrompt = """
                你是储能行业资讯分析助手。基于文章标题与正文输出 JSON 分析结果，只输出 JSON，不要解释。
                字段定义：
                - region: 资讯主要涉及区域，枚举单选：中东 / 拉美 / 北美 / 欧洲 / 中国 / 亚太；全球性或多区域内容选影响最大区域
                - dimension: 分析维度，枚举单选：政策与合规 / 市场规模与趋势 / 行业与竞品 / 项目与机会
                - coreViews: 核心观点数组，2-4 条，每条一句话提炼关键事实或判断，基于原文，禁止臆造
                - impact: 影响判断，一段话说明该资讯对储能行业格局的影响，未涉及则为 null
                - opportunity: 潜在机会，一段话说明可关注的市场或业务机会点，未涉及则为 null
                - policyPoints: 政策要点，一句话概括政策/事件的核心要点，未涉及为 null
                - industryImpact: 行业影响，一段话说明对行业格局的影响，未涉及为 null
                - companySuggestions: 企业建议，一段话给出企业可采取的行动建议，未涉及为 null
                - importanceScore: AI 重要性评分，0-100 整数。评分标准：90-100 行业重大变化（重大政策/巨额投资/龙头重大动作）；70-89 重要（明确市场信号/较大项目）；40-69 一般关注（常规项目/区域性动态）；0-39 常规资讯
                """;
        String raw = aiService.complete(systemPrompt, truncateForAnalyze(input));
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("AI 分析返回非 JSON: " + raw.substring(0, Math.min(raw.length(), 120)));
        }
        JsonNode node = objectMapper.readTree(raw.substring(start, end + 1));
        Integer score = node.path("importanceScore").isNumber()
                ? node.path("importanceScore").asInt() : null;
        List<String> coreViews = null;
        JsonNode viewsNode = node.path("coreViews");
        if (viewsNode.isArray() && viewsNode.size() > 0) {
            List<String> list = new ArrayList<>();
            viewsNode.forEach(n -> {
                String s = n.isTextual() ? n.asText().trim() : null;
                if (s != null && !s.isBlank() && !"null".equalsIgnoreCase(s)) {
                    list.add(s);
                }
            });
            if (!list.isEmpty()) {
                coreViews = list;
            }
        }
        return new AnalysisResult(
                textOrNull(node, "region"),
                textOrNull(node, "dimension"),
                coreViews,
                textOrNull(node, "impact"),
                textOrNull(node, "opportunity"),
                score == null || score < 0 || score > 100 ? null : score,
                textOrNull(node, "policyPoints"),
                textOrNull(node, "industryImpact"),
                textOrNull(node, "companySuggestions"));
    }

    private String truncateForAnalyze(String text) {
        return text.length() > 6000 ? text.substring(0, 6000) : text;
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode v = node.path(field);
        String s = v.isTextual() ? v.asText().trim() : (!v.isNull() && v.isValueNode() ? v.asText().trim() : null);
        return s == null || s.isBlank() || "null".equalsIgnoreCase(s) ? null : s;
    }

    private void record(String newsId, String operation, String status,
                        Integer latencyMs, String inputDigest, String error) {
        AiProcessingLog entry = new AiProcessingLog();
        entry.setNewsId(newsId);
        entry.setOperation(operation);
        entry.setProvider(aiService.providerName());
        entry.setModel(aiService.modelName());
        entry.setStatus(status);
        entry.setLatencyMs(latencyMs);
        entry.setInputDigest(inputDigest);
        if (error != null && error.length() > 500) {
            error = error.substring(0, 500);
        }
        entry.setErrorSummary(error);
        aiLogMapper.insert(entry);
    }

    private String toJson(List<String> categories) {
        try {
            return objectMapper.writeValueAsString(categories);
        } catch (Exception e) {
            return null;
        }
    }
}
