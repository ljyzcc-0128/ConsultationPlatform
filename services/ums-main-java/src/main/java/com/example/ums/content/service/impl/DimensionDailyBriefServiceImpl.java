package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.ai.model.AiProcessingLog;
import com.example.ums.common.util.UrlHashCalculator;
import com.example.ums.content.AnalysisBriefProperties;
import com.example.ums.content.dto.DailyBriefDto;
import com.example.ums.content.service.DimensionDailyBriefService;
import com.example.ums.llm.LlmAdapter;
import com.example.ums.llm.LlmProperties;
import com.example.ums.processing.mapper.AnalysisDailyMapper;
import com.example.ums.processing.mapper.NewsAnalysisMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpAnalysisDaily;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsAnalysis;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 分析中心维度每日 AI 综述实现。
 *
 * <p>查询路径零 LLM 调用：{@link #getBrief} 只读 DB（最新发布日 + SUCCESS 行），
 * 缺失时返回 null 由前端回退静态文案。
 *
 * <p>生成路径（XXL-JOB / 管理端手动触发）：
 * <ul>
 * <li>最新发布日（MAX(publish_date)）当日新闻按 cp_news_analysis.dimension 分组</li>
 * <li>sourceDigest（articleId 有序集合 SHA-256）相同且已有 SUCCESS 行 → 缓存跳过零 token</li>
 * <li>逐维度 LlmAdapter.structured 生成，单维度失败不中断（FAILED 只在无行时插入，
 *     不覆盖已 SUCCESS 的旧内容）</li>
 * <li>结果 upsert cp_analysis_daily + 记 ai_processing_log（operation=dimension_digest）</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(AnalysisBriefProperties.class)
public class DimensionDailyBriefServiceImpl implements DimensionDailyBriefService {

    private static final Logger log = LoggerFactory.getLogger(DimensionDailyBriefServiceImpl.class);

    /** 与 AnalysisQueryServiceImpl / AI v2 写库值一致的维度契约 */
    private static final List<String> DIMENSIONS = List.of(
            "政策与合规", "市场规模与趋势", "行业与竞品", "项目与机会");

    /** prompt 中的单条摘要截断 */
    private static final int PER_NEWS_SUMMARY_CHARS = 150;
    /** ai_processing_log.error_summary 截断 */
    private static final int ERROR_CHARS = 500;
    private static final int KEY_INSIGHTS_MAX = 5;
    private static final int FOCUS_ITEMS_MAX = 4;
    private static final int ACTIONS_MAX = 4;

    /** LLM 结构化输出契约（OpenAiCompatAdapter 用裸 ObjectMapper，必须容忍未知字段） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record DimensionBriefResult(
            String summary,
            String judgment,
            List<String> keyInsights,
            List<String> focusItems,
            List<String> actions) {
    }

    private final NewsMapper newsMapper;
    private final NewsAnalysisMapper newsAnalysisMapper;
    private final AnalysisDailyMapper analysisDailyMapper;
    private final AiLogMapper aiLogMapper;
    private final LlmAdapter llmAdapter;
    private final LlmProperties llmProperties;
    private final AnalysisBriefProperties briefProperties;
    private final ObjectMapper objectMapper;

    /** 生成任务并发防重入（XXL-JOB 与管理端手动触发可能撞车） */
    private final AtomicBoolean generating = new AtomicBoolean(false);

    @Override
    public DailyBriefDto getBrief(String dimension) {
        if (dimension == null || !DIMENSIONS.contains(dimension)) {
            return null;
        }
        LocalDate latest = latestPublishDate();
        if (latest == null) {
            return null;
        }
        CpAnalysisDaily row = analysisDailyMapper.selectByDateDimension(latest, dimension);
        if (row == null || !"SUCCESS".equals(row.getStatus())
                || row.getSummary() == null || row.getSummary().isBlank()) {
            return null;
        }
        return new DailyBriefDto(
                row.getStatDate(),
                row.getSummary(),
                parseList(row.getKeyInsights()),
                parseList(row.getFocusItems()),
                row.getNewsCount() != null ? row.getNewsCount() : 0,
                row.getGeneratedAt(),
                row.getAiModel());
    }

    @Override
    public GenerationReport generateForLatest(boolean force) {
        if (!generating.compareAndSet(false, true)) {
            return new GenerationReport(null, true, 0, 0, 0, 0,
                    List.of("已有生成任务进行中，本次跳过"));
        }
        try {
            return doGenerate(force);
        } finally {
            generating.set(false);
        }
    }

    private GenerationReport doGenerate(boolean force) {
        if (!briefProperties.isEnabled()) {
            return skipped("分析综述未启用（ums.analysis.brief.enabled=false）");
        }
        if (!llmProperties.isConfigured()) {
            return skipped("LLM 未配置（UMS_LLM_BASE_URL / UMS_LLM_API_KEY / UMS_LLM_MODEL）");
        }
        LocalDate latest = latestPublishDate();
        if (latest == null) {
            return skipped("库中无资讯数据");
        }

        List<CpNews> newsOfDay = newsOfDay(latest);
        Map<String, CpNewsAnalysis> analysisMap = loadAnalysis(newsOfDay);
        // 按维度分组（无 AI 分析行 / 无维度的不参与综述）
        Map<String, List<NewsInput>> byDimension = new LinkedHashMap<>();
        for (String dim : DIMENSIONS) {
            byDimension.put(dim, new ArrayList<>());
        }
        for (CpNews n : newsOfDay) {
            CpNewsAnalysis a = analysisMap.get(n.getArticleId());
            if (a == null || a.getDimension() == null || !byDimension.containsKey(a.getDimension())) {
                continue;
            }
            byDimension.get(a.getDimension()).add(new NewsInput(n, a));
        }

        int generated = 0;
        int cached = 0;
        int failed = 0;
        int emptyDimensions = 0;
        List<String> messages = new ArrayList<>();
        for (String dim : DIMENSIONS) {
            List<NewsInput> inputs = byDimension.get(dim);
            if (inputs.isEmpty()) {
                emptyDimensions++;
                messages.add(dim + "：当日无新闻，未生成");
                continue;
            }
            // 重要性降序（无评分排末尾）
            inputs.sort(Comparator.comparingInt((NewsInput i) ->
                    i.analysis().getImportanceScore() != null ? i.analysis().getImportanceScore() : -1).reversed());
            String digest = sourceDigest(inputs);
            CpAnalysisDaily existing = analysisDailyMapper.selectByDateDimension(latest, dim);
            if (!force && existing != null && "SUCCESS".equals(existing.getStatus())
                    && digest.equals(existing.getSourceDigest())) {
                cached++;
                messages.add(dim + "：输入未变化，缓存命中");
                continue;
            }
            try {
                generateOne(latest, dim, inputs, digest);
                generated++;
                messages.add(dim + "：已生成（" + inputs.size() + " 条输入）");
            } catch (Exception e) {
                failed++;
                String error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                messages.add(dim + "：生成失败 - " + error);
                log.warn("维度综述生成失败 date={} dimension={}", latest, dim, e);
                recordLog(dim, "FAILED", null, digest, error);
                // FAILED 只在无行时插入，不覆盖已 SUCCESS 的旧内容
                if (existing == null) {
                    upsert(failedRow(latest, dim, inputs.size(), digest, error));
                }
            }
        }
        log.info("维度每日综述完成 date={} force={} generated={} cached={} failed={} empty={}",
                latest, force, generated, cached, failed, emptyDimensions);
        return new GenerationReport(latest, false, generated, cached, failed, emptyDimensions, messages);
    }

    /** 单维度：LLM 生成 → clamp → upsert SUCCESS 行 → 记日志 */
    private void generateOne(LocalDate statDate, String dimension, List<NewsInput> inputs, String digest) {
        DimensionBriefResult result = llmAdapter.structured(
                systemPrompt(dimension), userPrompt(statDate, dimension, inputs),
                DimensionBriefResult.class);
        String summary = result.summary() != null ? result.summary().trim() : "";
        String judgment = result.judgment() != null ? result.judgment().trim() : "";
        List<String> keyInsights = clamp(result.keyInsights(), KEY_INSIGHTS_MAX);
        List<String> focusItems = clamp(result.focusItems(), FOCUS_ITEMS_MAX);
        List<String> actions = clamp(result.actions(), ACTIONS_MAX);
        if (summary.isBlank() || judgment.isBlank() || keyInsights.isEmpty()
                || focusItems.isEmpty() || actions.isEmpty()) {
            throw new IllegalStateException(
                    "LLM 输出不完整（summary/judgment/keyInsights/focusItems/actions 存在空值），拒绝落库");
        }

        CpAnalysisDaily row = new CpAnalysisDaily();
        row.setStatDate(statDate);
        row.setDimension(dimension);
        row.setSummary(summary);
        row.setJudgment(judgment);
        row.setKeyInsights(toJson(keyInsights));
        row.setFocusItems(toJson(focusItems));
        row.setActions(toJson(actions));
        row.setNewsCount(inputs.size());
        row.setSourceDigest(digest);
        row.setStatus("SUCCESS");
        row.setAiModel(llmProperties.getModel());
        row.setGeneratedAt(LocalDateTime.now());
        upsert(row);
        recordLog(dimension, "SUCCESS", null, digest, null);
    }

    private String systemPrompt(String dimension) {
        return """
                你是一名资深的储能行业分析师，负责为公司内部「%s」维度看板撰写每日综述。
                维度语境：%s

                你将收到当日已由 AI 初步加工的资讯列表（标题、区域、重要性评分、摘要、核心观点、影响判断、潜在机会）。
                请基于给定资讯进行高度整合分析，遵守：
                - 只依据给定资讯提炼，同一事件的多条资讯合并归纳，禁止编造资讯中不存在的信息
                - 优先突出重要性评分高的资讯，给出跨资讯的趋势归纳而非逐条罗列
                - 所有输出使用简体中文

                输出 JSON 对象，字段定义：
                - summary: 维度导语，120-200 字，一段话概括当日该维度的整体态势与最值得关注的方向
                - judgment: 态势判断，80-150 字，必须给出明确的方向性结论（如"机会扩大""短期承压""转折信号""风险聚集"等定性判断）
                  加 1-2 句支撑依据，并点明未来 1-4 周的走势方向；这是"分析师结论"，不是内容复述
                - keyInsights: 关键洞察数组，3-5 条，每条一句话（不超过 60 字），给出事实+判断式的洞察
                - focusItems: 重点关注数组，3-4 条，每条为 8-20 字的搜索关键词短语（用于站内资讯检索），聚焦当日热度主题
                - actions: 行动建议数组，3-4 条，每条 30-60 字，以动词开头给出可执行的下一步动作与方向
                  （如"建议重点跟踪……""可提前布局……""需规避……风险"），围绕公司业务视角：情报跟踪、市场布局、
                  风险规避、供应链决策；禁止空泛表述，必须落到具体对象
                """.formatted(dimension, DIMENSION_CONTEXT.get(dimension));
    }

    private String userPrompt(LocalDate statDate, String dimension, List<NewsInput> inputs) {
        StringBuilder sb = new StringBuilder();
        sb.append("统计日期：").append(statDate).append("\n")
          .append("分析维度：").append(dimension).append("\n")
          .append("资讯条数：").append(inputs.size()).append("\n\n");
        int limit = briefProperties.getMaxNewsPerDimension();
        int maxChars = briefProperties.getMaxInputChars();
        int count = 0;
        for (NewsInput input : inputs) {
            if (count >= limit || sb.length() >= maxChars) {
                break;
            }
            CpNews n = input.news();
            CpNewsAnalysis a = input.analysis();
            String block = """
                    ---
                    标题：%s
                    区域：%s
                    重要性：%s
                    摘要：%s
                    核心观点：%s
                    影响判断：%s
                    潜在机会：%s
                    """.formatted(
                    blank(n.getTitle()),
                    blank(a.getRegion()),
                    a.getImportanceScore() != null ? a.getImportanceScore() + "分" : "未知",
                    truncate(blank(n.getSummary()), PER_NEWS_SUMMARY_CHARS),
                    blank(a.getCoreViews()),
                    blank(a.getImpact()),
                    blank(a.getOpportunity()));
            sb.append(block);
            count++;
        }
        return sb.toString();
    }

    // ---------------- 数据访问 ----------------

    private LocalDate latestPublishDate() {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.select(CpNews::getPublishDate)
          .isNotNull(CpNews::getPublishDate)
          .orderByDesc(CpNews::getPublishDate)
          .last("LIMIT 1");
        CpNews latest = newsMapper.selectOne(qw);
        return latest != null ? latest.getPublishDate() : null;
    }

    private List<CpNews> newsOfDay(LocalDate date) {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.eq(CpNews::getPublishDate, date)
          .orderByDesc(CpNews::getPublishTime);
        List<CpNews> list = newsMapper.selectList(qw);
        return list != null ? list : new ArrayList<>();
    }

    private Map<String, CpNewsAnalysis> loadAnalysis(List<CpNews> news) {
        if (news.isEmpty()) {
            return new HashMap<>();
        }
        List<String> ids = news.stream().map(CpNews::getArticleId).toList();
        Map<String, CpNewsAnalysis> map = new HashMap<>();
        for (CpNewsAnalysis a : newsAnalysisMapper.selectBatchIds(ids)) {
            map.put(a.getNewsId(), a);
        }
        return map;
    }

    /** 输入资讯集合指纹：articleId 有序去重后 SHA-256（与顺序无关，插入/删除即可感知） */
    private String sourceDigest(List<NewsInput> inputs) {
        String joined = String.join(",",
                new TreeSet<>(inputs.stream().map(i -> i.news().getArticleId()).toList()));
        return UrlHashCalculator.sha256Hex(joined);
    }

    private void upsert(CpAnalysisDaily row) {
        analysisDailyMapper.upsert(row);
    }

    private CpAnalysisDaily failedRow(LocalDate statDate, String dimension,
                                      int newsCount, String digest, String error) {
        CpAnalysisDaily row = new CpAnalysisDaily();
        row.setStatDate(statDate);
        row.setDimension(dimension);
        row.setNewsCount(newsCount);
        row.setSourceDigest(digest);
        row.setStatus("FAILED");
        row.setAiModel(llmProperties.getModel());
        row.setErrorSummary(truncate(error, ERROR_CHARS));
        return row;
    }

    /** 记 ai_processing_log（newsId 可空，V7 起支持 qa/维度综述类非资讯级调用） */
    private void recordLog(String dimension, String status, Integer latencyMs,
                           String inputDigest, String error) {
        AiProcessingLog entry = new AiProcessingLog();
        entry.setNewsId(null);
        entry.setOperation("dimension_digest");
        entry.setProvider("llm-adapter");
        entry.setModel(llmProperties.getModel());
        entry.setStatus(status);
        entry.setLatencyMs(latencyMs);
        entry.setInputDigest(inputDigest);
        entry.setErrorSummary(truncate(error, ERROR_CHARS));
        aiLogMapper.insert(entry);
    }

    // ---------------- 工具 ----------------

    private List<String> parseList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            log.warn("综述列表字段解析失败，按空处理: {}", json.substring(0, Math.min(json.length(), 80)));
            return List.of();
        }
    }

    private String toJson(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list);
        } catch (Exception e) {
            throw new IllegalStateException("综述列表序列化失败", e);
        }
    }

    /** 过滤空白项 + 数量截断 */
    private List<String> clamp(List<String> list, int max) {
        if (list == null) {
            return List.of();
        }
        List<String> result = list.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .limit(max)
                .toList();
        return result;
    }

    private GenerationReport skipped(String reason) {
        return new GenerationReport(null, true, 0, 0, 0, 0, List.of(reason));
    }

    private String blank(String s) {
        return s != null ? s : "";
    }

    private String truncate(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) + "…" : s;
    }

    /** 维度 → 语境（prompt 的一部分） */
    private static final Map<String, String> DIMENSION_CONTEXT = Map.of(
            "政策与合规", "全球储能政策、法规、标准与补贴机制动态，关注合规要求、并网准入、本地化率要求与市场准入窗口",
            "市场规模与趋势", "全球及重点区域储能市场规模、装机量、细分场景（表前/表后/户储/工商业）与价格趋势",
            "行业与竞品", "储能产业链动态、技术路线演进与头部厂商竞争格局，关注产能布局、价格与毛利率、差异化策略",
            "项目与机会", "全球储能招标、签约、开工类项目动态，关注区域项目池、招标采购信号、并网排队与付款条件");

    private record NewsInput(CpNews news, CpNewsAnalysis analysis) {
    }
}
