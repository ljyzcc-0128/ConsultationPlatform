package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.ai.model.AiProcessingLog;
import com.example.ums.common.util.UrlHashCalculator;
import com.example.ums.content.MarketMetricExtractionProperties;
import com.example.ums.content.service.MarketMetricExtractionService;
import com.example.ums.llm.LlmAdapter;
import com.example.ums.llm.LlmProperties;
import com.example.ums.processing.mapper.MarketMetricMapper;
import com.example.ums.processing.mapper.NewsContentMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpMarketMetric;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsContent;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 「报告/数据集→结构化指标」LLM 抽取管道实现（排期#13，设计文档 §C2 通道）。
 *
 * <p>幂等策略：按 news_id 去重（同一资讯只抽取一次，重复触发零 token 成本）；
 * 落库走 {@link MarketMetricMapper#upsert} 按唯一键覆盖（同身份指标重抽安全）。
 * 门禁（契约冻结）：metric_code/period/value 齐全且 source_url 可溯源，不合格丢弃。
 * 口径：region 复用 {@link MarketQueryServiceImpl#normalizeRegion}；
 * unit 由 metric_code 唯一确定（installed/forecast→GWh，price→USD_per_kWh），
 * 不采信 LLM 自由输出的 unit，避免不一致。
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(MarketMetricExtractionProperties.class)
public class MarketMetricExtractionServiceImpl implements MarketMetricExtractionService {

    private static final Logger log = LoggerFactory.getLogger(MarketMetricExtractionServiceImpl.class);

    /** 指标编码合法值（契约冻结） */
    public static final Set<String> METRIC_CODES = Set.of("installed_gwh", "price_usd_kwh", "forecast_gwh");
    private static final String METRIC_INSTALLED = "installed_gwh";
    private static final String METRIC_PRICE = "price_usd_kwh";
    private static final String METRIC_FORECAST = "forecast_gwh";
    /** 细分市场合法值（与前端 SEGMENTS 同口径；全市场留空） */
    public static final Set<String> SEGMENTS = Set.of("大储", "工商储", "户储");

    /** 期间格式：YYYY 或 YYYY-MM */
    private static final Pattern PERIOD = Pattern.compile("\\d{4}(-\\d{2})?");
    /** ai_processing_log.error_summary 截断 */
    private static final int ERROR_CHARS = 500;

    private final NewsMapper newsMapper;
    private final NewsContentMapper newsContentMapper;
    private final MarketMetricMapper marketMetricMapper;
    private final AiLogMapper aiLogMapper;
    private final LlmAdapter llmAdapter;
    private final LlmProperties llmProperties;
    private final MarketMetricExtractionProperties props;

    /** 抽取任务并发防重入（xxl-job / 管理端手动可能撞车） */
    private final java.util.concurrent.atomic.AtomicBoolean extracting =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    @Override
    public ExtractionReport extractForLatest(boolean force) {
        LocalDate latest = latestPublishDate();
        if (latest == null) {
            return skipped("F 层信源库中无资讯数据");
        }
        return extractForDate(latest, force);
    }

    @Override
    public ExtractionReport extractForDate(LocalDate date, boolean force) {
        if (!extracting.compareAndSet(false, true)) {
            return new ExtractionReport(null, true, 0, 0, 0, 0,
                    List.of("已有抽取任务进行中，本次跳过"));
        }
        try {
            return doExtract(date, force);
        } finally {
            extracting.set(false);
        }
    }

    @Override
    public List<ExtractionReport> extractRange(LocalDate dateFrom, LocalDate dateTo, boolean force) {
        if (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo)) {
            log.warn("[market-metric-extract] 区间回填参数非法 dateFrom={} dateTo={}", dateFrom, dateTo);
            return List.of();
        }
        List<ExtractionReport> reports = new ArrayList<>();
        for (LocalDate d = dateFrom; !d.isAfter(dateTo); d = d.plusDays(1)) {
            reports.add(extractForDate(d, force));
        }
        log.info("[market-metric-extract] 区间回填完成 {} ~ {}，共 {} 天", dateFrom, dateTo, reports.size());
        return reports;
    }

    private ExtractionReport doExtract(LocalDate date, boolean force) {
        // ① 前置条件：开关与 LLM 配置
        if (!props.isEnabled()) {
            return skipped("市场指标抽取未启用（ums.analysis.market-metric.enabled=false）");
        }
        if (!llmProperties.isConfigured()) {
            return skipped("LLM 未配置（UMS_LLM_BASE_URL / UMS_LLM_API_KEY / UMS_LLM_MODEL）");
        }
        Set<String> sources = new HashSet<>(props.getSources());
        if (sources.isEmpty()) {
            return skipped("未配置抽取来源 ums.analysis.market-metric.sources");
        }

        // ② 输入：指定发布日 F 层信源全部入库资讯
        List<CpNews> newsOfDay = newsOfDay(date, sources);
        if (newsOfDay.isEmpty()) {
            return skipped("发布日 " + date + " 无 F 层信源资讯");
        }
        // 强制重抽：先删除该日期抽取得到的真实指标（is_demo=0），再整体重跑
        if (force) {
            List<String> ids = newsOfDay.stream().map(CpNews::getArticleId).toList();
            int purged = marketMetricMapper.delete(new LambdaQueryWrapper<CpMarketMetric>()
                    .in(CpMarketMetric::getNewsId, ids)
                    .eq(CpMarketMetric::getIsDemo, 0));
            log.info("[market-metric-extract] force 重抽：清除 date={} 已抽取指标 {} 条", date, purged);
        }
        // 幂等：过滤已抽取过的资讯（重复触发零 token）
        List<CpNews> pendingNews = new ArrayList<>();
        for (CpNews n : newsOfDay) {
            if (marketMetricMapper.countByNewsId(n.getArticleId()) == 0) {
                pendingNews.add(n);
                if (pendingNews.size() >= props.getMaxNewsPerRun()) {
                    break;
                }
            }
        }
        if (pendingNews.isEmpty()) {
            return new ExtractionReport(date, true, 0, 0, 0, 0,
                    List.of("当日 F 层资讯均已抽取过，缓存跳过"));
        }
        Map<String, String> bodies = loadBodies(pendingNews);

        int inserted = 0;
        int dropped = 0;
        int failedCalls = 0;
        List<String> messages = new ArrayList<>();

        // ③ 分包调用 LLM（一包一次调用，控制上下文长度）
        for (int from = 0; from < pendingNews.size(); from += props.getNewsPerCall()) {
            List<CpNews> batch = pendingNews.subList(from, Math.min(from + props.getNewsPerCall(), pendingNews.size()));
            ExtractionResult result;
            try {
                result = llmAdapter.structured(systemPrompt(), userPrompt(date, batch, bodies),
                        ExtractionResult.class);
            } catch (Exception e) {
                failedCalls++;
                String error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                messages.add("LLM 调用失败（" + batch.size() + " 条输入）：" + error);
                log.warn("[market-metric-extract] LLM 调用失败 date={} inputs={}", date, batch.size(), e);
                continue;
            }
            List<ExtractedMetric> metrics = result != null ? result.metrics() : null;
            for (ExtractedMetric m : metrics == null ? List.<ExtractedMetric>of() : metrics) {
                // 指标溯源信源 = 承载该资讯的信源（按 newsId 回溯，未命中回退批首条）
                CpNews carrier = newsById(pendingNews, m.newsId());
                if (carrier == null) {
                    carrier = batch.size() == 1 ? batch.get(0) : null;
                }
                if (carrier == null) {
                    dropped++;
                    messages.add("抽取条目缺 newsId，无法溯源，丢弃：" + m);
                    continue;
                }
                if (saveMetric(m, carrier)) {
                    inserted++;
                } else {
                    dropped++;
                }
            }
        }

        recordLog(inserted > 0 || failedCalls == 0 ? "SUCCESS" : "FAILED",
                inputDigest(pendingNews), failedCalls > 0 ? "failedCalls=" + failedCalls : null);
        log.info("[market-metric-extract] 完成 date={} scanned={} inserted={} dropped={} failedCalls={}",
                date, pendingNews.size(), inserted, dropped, failedCalls);
        return new ExtractionReport(date, false, pendingNews.size(), inserted, dropped, failedCalls, messages);
    }

    /** 单条指标落库：门禁校验 + 口径归一；返回是否入库（false=门禁丢弃）。 */
    private boolean saveMetric(ExtractedMetric m, CpNews carrier) {
        if (m == null || m.value() == null) {
            return false;
        }
        String metricCode = normalizeMetricCode(m.metricCode());
        if (metricCode == null) {
            return false;
        }
        String period = normalizePeriod(m.period());
        if (period == null) {
            return false;
        }
        String sourceCode = carrier.getSourceId();
        String sourceUrl = carrier.getOriginalUrl();
        if (sourceCode == null || sourceCode.isBlank() || sourceUrl == null || sourceUrl.isBlank()) {
            return false; // 门禁：source_url 必须可溯源
        }
        String region = MarketQueryServiceImpl.normalizeRegion(m.region());
        String segment = m.segment() != null && SEGMENTS.contains(m.segment().trim()) ? m.segment().trim() : "";
        marketMetricMapper.upsert(
                region,
                segment,
                metricCode,
                period,
                BigDecimal.valueOf(m.value()),
                unitOf(metricCode),
                normalizeDirection(m.direction()),
                isForecast(m, metricCode),
                sourceCode.trim(),
                sourceUrl,
                carrier.getArticleId(),
                LocalDateTime.now(ZoneOffset.UTC));
        return true;
    }

    /* ---------------- 口径归一 ---------------- */

    /** 指标编码归一：合法值采信，容忍变体（装机/价格/预测 中英文）映射，无法识别返回 null。 */
    static String normalizeMetricCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (METRIC_CODES.contains(s)) {
            return s;
        }
        if (s.contains("forecast") || s.contains("预测") || s.contains("展望")) {
            return METRIC_FORECAST;
        }
        if (s.contains("price") || s.contains("价格") || s.contains("均价") || s.contains("报价")) {
            return METRIC_PRICE;
        }
        if (s.contains("install") || s.contains("装机") || s.contains("新增容量") || s.contains("capacity")) {
            return METRIC_INSTALLED;
        }
        return null;
    }

    /** 单位由 metric_code 唯一确定（契约：价格用 USD_per_kWh，装机/预测用 GWh）。 */
    static String unitOf(String metricCode) {
        return METRIC_PRICE.equals(metricCode) ? "USD_per_kWh" : "GWh";
    }

    /** 期间归一：YYYY / YYYY-MM（容忍「2024年」「2024/01」等写法），不合法返回 null。 */
    static String normalizePeriod(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().replace("年", "").replace("月", "").replace("/", "-").trim();
        return PERIOD.matcher(s).matches() ? s : null;
    }

    /** 方向归一：up/down/flat，容忍中英文变体；无则空串。 */
    static String normalizeDirection(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.equals("up") || s.contains("涨") || s.contains("升") || s.contains("增")) {
            return "up";
        }
        if (s.equals("down") || s.contains("跌") || s.contains("降") || s.contains("减")) {
            return "down";
        }
        if (s.equals("flat") || s.contains("持平") || s.contains("稳")) {
            return "flat";
        }
        return "";
    }

    /** is_forecast：显式值优先；缺省时按 metric_code=forecast_gwh 推导。 */
    static Integer isForecast(ExtractedMetric m, String metricCode) {
        boolean forecast = m.isForecast() != null ? m.isForecast() : METRIC_FORECAST.equals(metricCode);
        return forecast ? 1 : 0;
    }

    /* ---------------- ③ LLM prompt ---------------- */

    /** LLM 结构化输出契约（裸 ObjectMapper 反序列化，必须容忍未知字段） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtractionResult(List<ExtractedMetric> metrics) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtractedMetric(
            String newsId,
            String region,
            String segment,
            String metricCode,
            String period,
            Double value,
            String unit,
            String direction,
            Boolean isForecast,
            Double confidence) {
    }

    private String systemPrompt() {
        return """
                你是一名资深的储能行业数据/情报分析师，任务是从研究报告、数据集、协会统计的正文中
                抽取「可入库的储能市场时间序列指标」。

                指标编码（metricCode，只能取以下三者之一）：
                - installed_gwh：新增装机（容量），值用 GWh 口径（原文若为 MWh 换算除以 1000）
                - price_usd_kwh：价格/均价，值用 USD/kWh 口径（原文若为元/Wh 按 1 美元≈7.2 元换算；
                  若为 USD/Wh 换算为 USD/kWh 乘 1000）
                - forecast_gwh：预测装机（容量），值用 GWh 口径

                抽取规则（宁缺毋滥，务必忠于原文，禁止编造数值）：
                - 仅抽取明确出现的**数值型时间序列指标**；纯描述性、无明确数值的内容不输出
                - period：指标对应的期间——年度用「YYYY」，月度用「YYYY-MM」；无期间或口径不明则不输出
                - region：指标覆盖的区域（国家/地区名；「全球/ worldwide / global」照原文写全球）
                - segment：细分市场（大储|工商储|户储），全市场/未细分留 null
                - value：指标数值（换算到上述口径后的数字，纯数字不带单位）
                - direction：数值相对上一期的方向（up|down|flat），无则 null
                - isForecast：预测值填 true，历史/已发生值填 false
                - confidence：该条确实是原文数据的置信度（0-1）
                - 原文若同一指标多期，逐期分别输出为多条
                - 与储能市场指标无关的报告/资讯输出空数组 metrics: []

                输出 JSON 对象，字段名严格按如下契约（不得省略/改名；newsId/metricCode/period/value 必填）：
                {"metrics": [{
                  "newsId": "照抄输入块中的 newsId 原文",
                  "region": "区域，未知填 null",
                  "segment": "大储|工商储|户储|null",
                  "metricCode": "installed_gwh|price_usd_kwh|forecast_gwh",
                  "period": "YYYY 或 YYYY-MM",
                  "value": 123.4,
                  "unit": "GWh|USD_per_kWh",
                  "direction": "up|down|flat|null",
                  "isForecast": true,
                  "confidence": 0.9
                }]}
                无可用指标输出 {"metrics": []}。
                """;
    }

    private String userPrompt(LocalDate statDate, List<CpNews> batch, Map<String, String> bodies) {
        StringBuilder sb = new StringBuilder();
        sb.append("发布日期：").append(statDate).append("\n")
          .append("资讯条数：").append(batch.size()).append("\n\n");
        for (CpNews n : batch) {
            String body = bodies.getOrDefault(n.getArticleId(), "");
            String block = """
                    ---
                    newsId：%s
                    信源：%s
                    标题：%s
                    正文：%s
                    AI 摘要：%s
                    """.formatted(
                    n.getArticleId(),
                    blank(n.getSourceName()),
                    blank(n.getTitle()),
                    truncate(body, props.getMaxBodyChars()),
                    truncate(blank(n.getSummary()), 200));
            sb.append(block);
        }
        return sb.toString();
    }

    /* ---------------- 数据访问 ---------------- */

    /** F 层信源库内最新发布日（MAX(publish_date)，受限信源集合） */
    private LocalDate latestPublishDate() {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.select(CpNews::getPublishDate)
          .in(CpNews::getSourceId, props.getSources())
          .isNotNull(CpNews::getPublishDate)
          .orderByDesc(CpNews::getPublishDate)
          .last("LIMIT 1");
        CpNews latest = newsMapper.selectOne(qw);
        return latest != null ? latest.getPublishDate() : null;
    }

    private List<CpNews> newsOfDay(LocalDate date, Set<String> sources) {
        LambdaQueryWrapper<CpNews> qw = new LambdaQueryWrapper<>();
        qw.eq(CpNews::getPublishDate, date)
          .in(CpNews::getSourceId, sources)
          .orderByDesc(CpNews::getPublishTime);
        List<CpNews> list = newsMapper.selectList(qw);
        return list != null ? list : new ArrayList<>();
    }

    /** 批量加载正文（cp_news_content 与 cp_news 1:1） */
    private Map<String, String> loadBodies(List<CpNews> news) {
        Map<String, String> map = new HashMap<>();
        if (news.isEmpty()) {
            return map;
        }
        List<String> ids = news.stream().map(CpNews::getArticleId).toList();
        for (CpNewsContent c : newsContentMapper.selectBatchIds(ids)) {
            map.put(c.getNewsId(), c.getBody() != null ? c.getBody() : "");
        }
        return map;
    }

    /** 按 newsId 在候选集合内回溯源资讯 */
    private static CpNews newsById(List<CpNews> news, String newsId) {
        if (newsId == null || newsId.isBlank()) {
            return null;
        }
        for (CpNews n : news) {
            if (newsId.equals(n.getArticleId())) {
                return n;
            }
        }
        return null;
    }

    /** 记 ai_processing_log（operation=market_metric_extract，非资讯级调用 newsId 置空） */
    private void recordLog(String status, String inputDigest, String error) {
        AiProcessingLog entry = new AiProcessingLog();
        entry.setNewsId(null);
        entry.setOperation("market_metric_extract");
        entry.setProvider("llm-adapter");
        entry.setModel(llmProperties.getModel());
        entry.setStatus(status);
        entry.setInputDigest(inputDigest);
        entry.setErrorSummary(error != null ? truncate(error, ERROR_CHARS) : null);
        aiLogMapper.insert(entry);
    }

    /** 本次输入资讯指纹（有序去重 articleId 的 SHA-256，供审计） */
    private String inputDigest(List<CpNews> news) {
        String joined = String.join(",", new java.util.TreeSet<>(news.stream().map(CpNews::getArticleId).toList()));
        return UrlHashCalculator.sha256Hex(joined);
    }

    private ExtractionReport skipped(String reason) {
        return new ExtractionReport(null, true, 0, 0, 0, 0, List.of(reason));
    }

    private static String blank(String s) {
        return s != null ? s : "";
    }

    private static String truncate(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
