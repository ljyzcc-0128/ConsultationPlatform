package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.ai.model.AiProcessingLog;
import com.example.ums.common.util.UrlHashCalculator;
import com.example.ums.content.CompetitorExtractionProperties;
import com.example.ums.content.service.CompetitorEventExtractionService;
import com.example.ums.llm.LlmAdapter;
import com.example.ums.llm.LlmProperties;
import com.example.ums.processing.mapper.CompetitorEventMapper;
import com.example.ums.processing.mapper.CompetitorMapper;
import com.example.ums.processing.mapper.NewsContentMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.mapper.ProductSpecMapper;
import com.example.ums.processing.model.CpCompetitorEvent;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsContent;
import com.example.ums.processing.model.CpProductSpec;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 竞对事件 AI 自动抽取管道实现（七环节见 {@link CompetitorEventExtractionService}）。
 *
 * <p>幂等策略：按 news_id 去重（同一新闻只抽取一次，重复触发零 token 成本）；
 * 跨源同事件按标题相似度（归一化后相等或互为包含）去重；
 * 置信度低于 ums.analysis.competitor-extraction.min-confidence 的事件落库为
 * PENDING（待人工确认），查询侧（竞品页动态列表/首页 KPI）只统计 PUBLISHED。
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(CompetitorExtractionProperties.class)
public class CompetitorEventExtractionServiceImpl implements CompetitorEventExtractionService {

    private static final Logger log = LoggerFactory.getLogger(CompetitorEventExtractionServiceImpl.class);

    /** LLM 抽取六类事件原类目 */
    public static final Set<String> CATEGORIES = Set.of("签约", "订单", "出货", "新品", "扩产", "中标");
    /** 六类原类目 → 页面五类（前端 EVENT_TYPES 筛选契约：新品发布/技术突破/市场拓展/产能布局/经营动态） */
    private static final Map<String, String> CATEGORY_TO_EVENT_TYPE = Map.of(
            "签约", "市场拓展",
            "订单", "市场拓展",
            "中标", "市场拓展",
            "出货", "经营动态",
            "新品", "新品发布",
            "扩产", "产能布局");
    /** 细分市场合法值 */
    public static final Set<String> SEGMENTS = Set.of("大储", "工商储", "户储");
    /** 应用场景合法值（市场规模与趋势·市场结构口径，与前端筛选项一致；无法判断为空） */
    public static final Set<String> SCENARIOS =
            Set.of("独立储能", "光伏配储", "风电配储", "微电网", "备电", "AIDC", "其他");
    /** 重要度合法值 */
    private static final Set<String> IMPORTANCES = Set.of("P1", "P2", "P3");
    /** ai_processing_log.error_summary 截断 */
    private static final int ERROR_CHARS = 500;

    /** 归一化时剔除的分隔符/标点（保留中英文与数字） */
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** 容量「数值 + 单位」识别（GWh/MWh/kWh，含中文单位；LLM 漏抽时从标题/摘要兜底） */
    private static final Pattern CAPACITY_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(GWh|MWh|kWh|吉瓦时|兆瓦时|千瓦时)", Pattern.CASE_INSENSITIVE);

    private final NewsMapper newsMapper;
    private final NewsContentMapper newsContentMapper;
    private final CompetitorMapper competitorMapper;
    private final CompetitorEventMapper competitorEventMapper;
    private final ProductSpecMapper productSpecMapper;
    private final AiLogMapper aiLogMapper;
    private final LlmAdapter llmAdapter;
    private final LlmProperties llmProperties;
    private final CompetitorExtractionProperties props;
    private final ObjectMapper objectMapper;

    /** 抽取任务并发防重入（xxl-job / 事件驱动 / 管理端手动可能撞车） */
    private final AtomicBoolean extracting = new AtomicBoolean(false);

    @Override
    public ExtractionReport extractForLatest(boolean force) {
        LocalDate latest = latestPublishDate();
        if (latest == null) {
            return skipped("库中无资讯数据");
        }
        return extractForDate(latest, force);
    }

    @Override
    public ExtractionReport extractForDate(LocalDate date, boolean force) {
        if (!extracting.compareAndSet(false, true)) {
            return new ExtractionReport(null, true, 0, 0, 0, 0, 0, 0, 0,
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
            log.warn("[competitor-extract] 区间回填参数非法 dateFrom={} dateTo={}", dateFrom, dateTo);
            return List.of();
        }
        List<ExtractionReport> reports = new ArrayList<>();
        for (LocalDate d = dateFrom; !d.isAfter(dateTo); d = d.plusDays(1)) {
            reports.add(extractForDate(d, force));
        }
        log.info("[competitor-extract] 区间回填完成 {} ~ {}，共 {} 天", dateFrom, dateTo, reports.size());
        return reports;
    }

    private ExtractionReport doExtract(LocalDate latest, boolean force) {
        // ①⑦ 前置条件：开关与 LLM 配置
        if (!props.isEnabled()) {
            return skipped("竞对事件抽取未启用（ums.analysis.competitor-extraction.enabled=false）");
        }
        if (!llmProperties.isConfigured()) {
            return skipped("LLM 未配置（UMS_LLM_BASE_URL / UMS_LLM_API_KEY / UMS_LLM_MODEL）");
        }

        // ② 输入：指定发布日全部入库新闻
        List<CpNews> newsOfDay = newsOfDay(latest);
        if (newsOfDay.isEmpty()) {
            return skipped("发布日 " + latest + " 无新闻");
        }
        // 强制重抽：先删除该日期已发布的真实事件（is_demo=0），再整体重跑
        if (force) {
            int purged = competitorEventMapper.delete(new LambdaQueryWrapper<CpCompetitorEvent>()
                    .eq(CpCompetitorEvent::getEventDate, latest)
                    .eq(CpCompetitorEvent::getIsDemo, 0));
            log.info("[competitor-extract] force 重抽：清除 date={} 已发布真实事件 {} 条", latest, purged);
        }
        // 幂等：过滤已抽取过的新闻（重复触发零 token）
        List<CpNews> pendingNews = new ArrayList<>();
        for (CpNews n : newsOfDay) {
            if (competitorEventMapper.countByNewsId(n.getArticleId()) == 0) {
                pendingNews.add(n);
                if (pendingNews.size() >= props.getMaxNewsPerRun()) {
                    break;
                }
            }
        }
        if (pendingNews.isEmpty()) {
            return new ExtractionReport(latest, true, 0, 0, 0, 0, 0, 0, 0,
                    List.of("当日新闻均已抽取过，缓存跳过"));
        }
        // ② 竞对名单上下文（仅抽取名单内公司，控制误报）；拷贝为可变 Map 以便本轮内学习到的别名即时生效
        List<Map<String, Object>> watchlist = new ArrayList<>();
        for (Map<String, Object> c : competitorMapper.selectActiveCompetitors()) {
            watchlist.add(new HashMap<>(c));
        }
        if (watchlist.isEmpty()) {
            return skipped("竞对名单为空（cp_competitor 无 ACTIVE 记录）");
        }
        // 本轮从正文学习到新别名的企业 id（任务尾统一回写 cp_competitor.aliases）
        Set<Long> dirtyAliasCompanies = new java.util.HashSet<>();
        // 正文批量加载（1:1 共享主键）
        Map<String, String> bodies = loadBodies(pendingNews);
        // ⑥ 质量控制：去重基准 = 近 N 天已入库标题（拷贝为可变列表：发布成功的新标题需加入）
        List<String> recentTitles = new ArrayList<>(
                competitorEventMapper.selectTitlesSince(latest.minusDays(props.getDedupWindowDays())));

        int inserted = 0;
        int pendingReview = 0;
        int duplicates = 0;
        int noCompany = 0;
        int productsInserted = 0;
        int failedCalls = 0;
        List<String> messages = new ArrayList<>();

        // ③ 分包调用 LLM（一包一次调用，控制上下文长度）
        for (int from = 0; from < pendingNews.size(); from += props.getNewsPerCall()) {
            List<CpNews> batch = pendingNews.subList(from, Math.min(from + props.getNewsPerCall(), pendingNews.size()));
            ExtractionResult result;
            try {
                result = llmAdapter.structured(systemPrompt(watchlist), userPrompt(latest, batch, bodies),
                        ExtractionResult.class);
            } catch (Exception e) {
                failedCalls++;
                String error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                messages.add("LLM 调用失败（" + batch.size() + " 条输入）：" + error);
                log.warn("[competitor-extract] LLM 调用失败 date={} inputs={}", latest, batch.size(), e);
                continue;
            }
            List<ExtractedEvent> events = result != null ? result.events() : null;
            for (ExtractedEvent ev : events == null ? List.<ExtractedEvent>of() : events) {
                InsertOutcome outcome = saveEvent(ev, watchlist, recentTitles, latest, dirtyAliasCompanies);
                switch (outcome.kind()) {
                    case INSERTED -> {
                        inserted++;
                        if ("PENDING".equals(outcome.reviewStatus())) {
                            pendingReview++;
                        } else {
                            recentTitles.add(ev.title());
                        }
                    }
                    case DUPLICATE -> duplicates++;
                    case NO_COMPANY -> noCompany++;
                    case INVALID -> messages.add("无效抽取被丢弃：" + ev);
                }
            }
            // 产品/技术对标：产品名 × 企业幂等落库（同一产品不重复建档）
            List<ExtractedProduct> products = result != null ? result.products() : null;
            for (ExtractedProduct product : products == null ? List.<ExtractedProduct>of() : products) {
                if (saveProduct(product, watchlist)) {
                    productsInserted++;
                }
            }
        }

        // 别名学习结果回写（真实数据：raw 正文里出现的新写法沉淀回竞对名单，提升后续命中）
        flushLearnedAliases(watchlist, dirtyAliasCompanies);
        recordLog(inserted > 0 || failedCalls == 0 ? "SUCCESS" : "FAILED",
                inputDigest(pendingNews), failedCalls > 0 ? "failedCalls=" + failedCalls : null);
        log.info("[competitor-extract] 完成 date={} scanned={} inserted={} products={} pending={} dup={} noCompany={} failedCalls={}",
                latest, pendingNews.size(), inserted, productsInserted, pendingReview, duplicates, noCompany, failedCalls);
        return new ExtractionReport(latest, false, pendingNews.size(), inserted, pendingReview,
                duplicates, noCompany, productsInserted, failedCalls, messages);
    }

    /* ---------------- 单条事件处理：④ 细分归类 → ⑤ 落库溯源 → ⑥ 质量控制 ---------------- */

    private enum OutcomeKind { INSERTED, DUPLICATE, NO_COMPANY, INVALID }

    private record InsertOutcome(OutcomeKind kind, String reviewStatus) {
        static InsertOutcome of(OutcomeKind kind) { return new InsertOutcome(kind, null); }
    }

    private InsertOutcome saveEvent(ExtractedEvent ev, List<Map<String, Object>> watchlist,
                                    List<String> recentTitles, LocalDate latest, Set<Long> dirtyAliasCompanies) {
        // 结构校验：必要字段（公司名/类型/标题）缺失即丢弃
        if (ev == null || ev.companyName() == null || ev.companyName().isBlank()
                || ev.title() == null || ev.title().isBlank()) {
            return InsertOutcome.of(OutcomeKind.INVALID);
        }
        String category = normalizeCategory(ev.eventType());
        if (category == null) {
            return InsertOutcome.of(OutcomeKind.INVALID);
        }
        Map<String, Object> company = resolveCompany(ev.companyName(), watchlist);
        if (company == null) {
            return InsertOutcome.of(OutcomeKind.NO_COMPANY);
        }
        // 别名自动学习：正文新写法沉淀到该企业别名（本轮内即时生效，任务尾回写 DB）
        learnAliases(company, ev.companyAliases(), dirtyAliasCompanies);
        String title = ev.title().trim();
        // ⑥ 标题相似度去重（跨源同事件防重复入库）
        if (isDuplicateTitle(title, recentTitles)) {
            return InsertOutcome.of(OutcomeKind.DUPLICATE);
        }
        double confidence = ev.confidence() != null ? Math.max(0, Math.min(1, ev.confidence())) : 0.5;

        CpCompetitorEvent row = new CpCompetitorEvent();
        row.setCompetitorId(((Number) company.get("id")).longValue());
        row.setEventType(CATEGORY_TO_EVENT_TYPE.get(category));
        row.setEventCategory(category);
        row.setTitle(truncate(title, 255));
        row.setSummary(truncate(blank(ev.summary()).trim(), 512));
        row.setImportance(clampImportance(ev.importance()));
        row.setEventDate(latest);
        row.setNewsId(ev.newsId());
        row.setIsDemo(0);
        // ④ 细分归类：容量归一阈值优先 → LLM 上下文 → 文本关键词 → 企业覆盖细分兜底（MOU 无容量）
        String segment = classifySegment(ev);
        if (segment == null) {
            segment = companyDefaultSegment(company);
        }
        row.setSegment(segment != null ? segment : "大储");
        row.setScenario(normalizeScenario(ev.scenario()));
        // 区域归一：自由文本 region 归一为国家/地区（省市→中国、国名变体归一），复用市场规模页口径；空值不落库
        String rawRegion = blank(ev.region()).trim();
        row.setRegion(rawRegion.isEmpty() ? null
                : truncate(MarketQueryServiceImpl.normalizeRegion(rawRegion), 64));
        row.setConfidence(BigDecimal.valueOf(confidence).setScale(3, RoundingMode.HALF_UP));
        row.setReviewStatus(confidence < props.getMinConfidence() ? "PENDING" : "PUBLISHED");
        // 事件容量落库（供竞品页「竞争格局概览」聚合）：MWh/GWh/kWh 归一为 MWh（LLM 优先、原文兜底）；仅正数落库
        Double capacityMwh = capacityMwhOf(ev);
        if (capacityMwh != null && capacityMwh > 0) {
            row.setCapacityMwh(BigDecimal.valueOf(capacityMwh).setScale(3, RoundingMode.HALF_UP));
        }
        // 溯源：来源名称 = 新闻信源
        CpNews source = newsById(ev.newsId());
        row.setSourceName(source != null ? truncate(source.getSourceName(), 128) : null);
        competitorEventMapper.insert(row);
        return new InsertOutcome(OutcomeKind.INSERTED, row.getReviewStatus());
    }

    /**
     * ⑤ 产品/技术对标落库：companyName/productName 非空且命中名单。
     * upsert 策略：同名产品已存在时，用本次抽取的非空新值回填既有行为 null 的字段
     * （不用 null 覆盖既有值），使再次抽取可补齐新增维度；不存在则新增一行。
     *
     * @return 是否新写入一条产品规格（回填既有行返回 false）
     */
    private boolean saveProduct(ExtractedProduct p, List<Map<String, Object>> watchlist) {
        if (p == null || p.companyName() == null || p.companyName().isBlank()
                || p.productName() == null || p.productName().isBlank()) {
            return false;
        }
        Map<String, Object> company = resolveCompany(p.companyName(), watchlist);
        if (company == null) {
            return false;
        }
        long competitorId = ((Number) company.get("id")).longValue();
        String productName = truncate(p.productName().trim(), 128);
        CpProductSpec row = new CpProductSpec();
        row.setCompetitorId(competitorId);
        row.setProductName(productName);
        row.setProductType(blankOrNull(truncate(blank(p.productType()).trim(), 16)));
        row.setSegment(classifyProductSegment(p.segment()));
        row.setCapacityValue(p.capacityValue() != null
                ? BigDecimal.valueOf(p.capacityValue()).setScale(3, RoundingMode.HALF_UP) : null);
        row.setCapacityUnit(blankOrNull(truncate(blank(p.capacityUnit()).trim(), 8)));
        row.setEfficiencyPct(p.efficiencyPct() != null
                ? BigDecimal.valueOf(p.efficiencyPct()).setScale(2, RoundingMode.HALF_UP) : null);
        // 报价：仅正数落库（元/Wh），保留 4 位小数；口径说明可空
        row.setPricePerWh(p.pricePerWh() != null && p.pricePerWh() > 0
                ? BigDecimal.valueOf(p.pricePerWh()).setScale(4, RoundingMode.HALF_UP) : null);
        row.setPriceNote(blankOrNull(truncate(blank(p.priceNote()).trim(), 255)));
        row.setTechRoute(blankOrNull(truncate(blank(p.techRoute()).trim(), 128)));
        row.setSafetyPlan(blankOrNull(truncate(blank(p.safetyPlan()).trim(), 255)));
        row.setCoreSellingPoint(blankOrNull(truncate(blank(p.coreSellingPoint()).trim(), 255)));
        row.setPainPoint(blankOrNull(truncate(blank(p.painPoint()).trim(), 255)));
        row.setOverallSolution(blankOrNull(truncate(blank(p.overallSolution()).trim(), 255)));
        row.setValuePositioning(blankOrNull(truncate(blank(p.valuePositioning()).trim(), 255)));

        Long existingId = productSpecMapper.selectIdByCompanyAndName(competitorId, productName);
        if (existingId != null) {
            // 回填：仅以非空新值覆盖既有行为 null 的字段，不用 null 覆盖既有值
            CpProductSpec existing = productSpecMapper.selectById(existingId);
            if (existing == null) {
                return false;
            }
            boolean changed = false;
            changed |= fillIfAbsent(existing::getProductType, existing::setProductType, row.getProductType());
            changed |= fillIfAbsent(existing::getCapacityValue, existing::setCapacityValue, row.getCapacityValue());
            changed |= fillIfAbsent(existing::getCapacityUnit, existing::setCapacityUnit, row.getCapacityUnit());
            changed |= fillIfAbsent(existing::getEfficiencyPct, existing::setEfficiencyPct, row.getEfficiencyPct());
            changed |= fillIfAbsent(existing::getPricePerWh, existing::setPricePerWh, row.getPricePerWh());
            changed |= fillIfAbsent(existing::getPriceNote, existing::setPriceNote, row.getPriceNote());
            changed |= fillIfAbsent(existing::getTechRoute, existing::setTechRoute, row.getTechRoute());
            changed |= fillIfAbsent(existing::getSafetyPlan, existing::setSafetyPlan, row.getSafetyPlan());
            changed |= fillIfAbsent(existing::getCoreSellingPoint, existing::setCoreSellingPoint, row.getCoreSellingPoint());
            changed |= fillIfAbsent(existing::getPainPoint, existing::setPainPoint, row.getPainPoint());
            changed |= fillIfAbsent(existing::getOverallSolution, existing::setOverallSolution, row.getOverallSolution());
            changed |= fillIfAbsent(existing::getValuePositioning, existing::setValuePositioning, row.getValuePositioning());
            if (changed) {
                productSpecMapper.updateById(existing);
            }
            return false;
        }
        row.setIsDemo(0);
        row.setSourceName("信源抽取");
        productSpecMapper.insert(row);
        return true;
    }

    /** 仅当既有值为 null 且新值非 null 时回填（返回是否发生变更），避免 null 覆盖既有数据 */
    private static <T> boolean fillIfAbsent(java.util.function.Supplier<T> getter,
                                            java.util.function.Consumer<T> setter, T value) {
        if (getter.get() == null && value != null) {
            setter.accept(value);
            return true;
        }
        return false;
    }

    /** 产品细分归类：合法值采信，否则默认"大储"（cp_product_spec.segment 非空列） */
    static String classifyProductSegment(String raw) {
        return raw != null && SEGMENTS.contains(raw.trim()) ? raw.trim() : "大储";
    }

    /**
     * ④ 细分市场自动归类：容量阈值规则优先（≥5MWh 大储 / 20kWh-5MWh 工商储 / &lt;20kWh 户储），
     * 无容量数字时依次采信 LLM 上下文判断、事件文本关键词；仍无法判断返回 null（由企业覆盖细分兜底）。
     */
    static String classifySegment(ExtractedEvent ev) {
        Double mwh = capacityMwhOf(ev);
        if (mwh != null && mwh > 0) {
            if (mwh >= 5) {
                return "大储";
            }
            // 20kWh（0.02MWh）为户储上限；0.02-5MWh 归工商储（含大规格延伸口径）
            return mwh < 0.02 ? "户储" : "工商储";
        }
        String llm = ev.segment();
        if (llm != null && SEGMENTS.contains(llm.trim())) {
            return llm.trim();
        }
        return segmentFromText(blank(ev.title()) + " " + blank(ev.summary()));
    }

    /**
     * 容量归一为 MWh：LLM 字段优先（MWh &gt; GWh &gt; kWh），均缺失时用原文「数值+单位」正则兜底，
     * 无法识别返回 null；命中率提升主通道（C1-b）。
     */
    static Double capacityMwhOf(ExtractedEvent ev) {
        if (ev.capacityMwh() != null && ev.capacityMwh() > 0) {
            return ev.capacityMwh();
        }
        if (ev.capacityGwh() != null && ev.capacityGwh() > 0) {
            return ev.capacityGwh() * 1000.0;
        }
        if (ev.capacityKwh() != null && ev.capacityKwh() > 0) {
            return ev.capacityKwh() / 1000.0;
        }
        return extractCapacityMwh(blank(ev.title()) + " " + blank(ev.summary()));
    }

    /** 从自由文本识别首个「数值+单位」容量并归一为 MWh（GWh×1000 / MWh / kWh÷1000），无匹配返回 null */
    static Double extractCapacityMwh(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher m = CAPACITY_PATTERN.matcher(text);
        while (m.find()) {
            double value;
            try {
                value = Double.parseDouble(m.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (value <= 0) {
                continue;
            }
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            return switch (unit) {
                case "gwh", "吉瓦时" -> value * 1000.0;
                case "kwh", "千瓦时" -> value / 1000.0;
                default -> value; // mwh / 兆瓦时
            };
        }
        return null;
    }

    /** 细分市场关键词兜底：户储/工商储/大储，无法判断返回 null */
    static String segmentFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String s = text.toLowerCase(Locale.ROOT);
        if (s.contains("户用") || s.contains("户储") || s.contains("家用") || s.contains("家储")
                || s.contains("家庭") || s.contains("住宅")) {
            return "户储";
        }
        if (s.contains("工商业") || s.contains("工商储") || s.contains("园区") || s.contains("备电")
                || s.contains("微电网") || s.contains("一体柜")) {
            return "工商储";
        }
        if (s.contains("电网侧") || s.contains("表前") || s.contains("独立储能") || s.contains("大储")
                || s.contains("gwh")) {
            return "大储";
        }
        return null;
    }

    /** 企业覆盖细分兜底（MOU/框架协议等无容量事件）：取 cp_competitor.segments 首个合法细分，无则 null */
    private String companyDefaultSegment(Map<String, Object> company) {
        for (String seg : parseJsonArray(company.get("segments"))) {
            if (SEGMENTS.contains(seg)) {
                return seg;
            }
        }
        return null;
    }

    /** 解析 JSON 字符串数组（["a","b"]）或已反序列化的 List 为字符串列表；非法返回空列表 */
    static List<String> parseJsonArray(Object raw) {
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
        if (s.startsWith("[")) {
            s = s.substring(1);
        }
        if (s.endsWith("]")) {
            s = s.substring(0, s.length() - 1);
        }
        List<String> out = new ArrayList<>();
        for (String part : s.split(",")) {
            String a = part.trim().replaceAll("^\"|\"$", "");
            if (!a.isEmpty()) {
                out.add(a);
            }
        }
        return out;
    }

    /** 企业别名列表（cp_competitor.aliases JSON 数组） */
    static List<String> aliasesOf(Map<String, Object> competitor) {
        return parseJsonArray(competitor.get("aliases"));
    }

    /**
     * 别名自动学习：把 LLM 从真实正文识别出的该企业其他写法并入 aliases
     * （归一去重、长度与数量受限），仅在本轮名单副本上生效；变更的企业 id 记入 dirty 供任务尾回写。
     */
    private void learnAliases(Map<String, Object> company, List<String> candidates, Set<Long> dirty) {
        if (company == null || candidates == null || candidates.isEmpty()) {
            return;
        }
        Long id = toLong(company.get("id"));
        if (id == null) {
            return;
        }
        String nameNorm = normalize(blank((String) company.get("name")));
        List<String> aliases = new ArrayList<>(aliasesOf(company));
        Set<String> seen = new java.util.HashSet<>();
        for (String a : aliases) {
            seen.add(normalize(a));
        }
        boolean changed = false;
        for (String raw : candidates) {
            String alias = raw == null ? "" : raw.trim();
            if (alias.isEmpty() || alias.length() > 32) {
                continue;
            }
            String norm = normalize(alias);
            // 过短/与标准名相同/已存在 → 跳过；单企业别名上限 10 个
            if (norm.length() < 2 || norm.equals(nameNorm) || seen.contains(norm)) {
                continue;
            }
            if (aliases.size() >= 10) {
                break;
            }
            aliases.add(alias);
            seen.add(norm);
            changed = true;
        }
        if (changed) {
            company.put("aliases", toJsonArray(aliases));
            dirty.add(id);
        }
    }

    /** 任务尾回写本轮学习到的别名（失败仅告警，不影响抽取结果） */
    private void flushLearnedAliases(List<Map<String, Object>> watchlist, Set<Long> dirty) {
        if (dirty == null || dirty.isEmpty()) {
            return;
        }
        for (Map<String, Object> c : watchlist) {
            Long id = toLong(c.get("id"));
            if (id == null || !dirty.contains(id)) {
                continue;
            }
            try {
                competitorMapper.updateAliases(id, String.valueOf(c.get("aliases")));
            } catch (Exception e) {
                log.warn("[competitor-extract] 别名回写失败 id={}", id, e);
            }
        }
    }

    /** 字符串列表 → JSON 数组字符串（别名仅含简单 token，转义双引号即可） */
    private static String toJsonArray(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(values.get(i).replace("\"", "")).append('"');
        }
        return sb.append(']').toString();
    }

    private static Long toLong(Object v) {
        return v instanceof Number n ? n.longValue() : null;
    }

    /**
     * 应用场景归一化：合法枚举值采信，容忍常见变体（储能/配储/AIDC/数据中心等）映射回七类，无法识别返回 null。
     */
    static String normalizeScenario(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        if (SCENARIOS.contains(s)) {
            return s;
        }
        if (s.contains("AIDC") || s.contains("aidc") || s.contains("数据中心") || s.contains("算力")) {
            return "AIDC";
        }
        if (s.contains("光伏")) {
            return "光伏配储";
        }
        if (s.contains("风电") || s.contains("风力")) {
            return "风电配储";
        }
        if (s.contains("微电网") || s.contains("微网")) {
            return "微电网";
        }
        if (s.contains("备电") || s.contains("备用")) {
            return "备电";
        }
        if (s.contains("独立") || s.contains("电网侧") || s.contains("表前")) {
            return "独立储能";
        }
        return "其他";
    }

    /** 六类原类目归一化（容忍 LLM 输出「新品发布」「扩产规划」等变体，关键词映射回六类） */
    static String normalizeCategory(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (CATEGORIES.contains(s)) {
            return s;
        }
        if (s.contains("签约") || s.contains("协议") || s.contains("合作")) {
            return "签约";
        }
        if (s.contains("订单") || s.contains("供货")) {
            return "订单";
        }
        if (s.contains("中标") || s.contains("获选")) {
            return "中标";
        }
        if (s.contains("出货") || s.contains("交付")) {
            return "出货";
        }
        if (s.contains("新品") || s.contains("发布") || s.contains("产品")
                || s.contains("迭代") || s.contains("升级") || s.contains("改版") || s.contains("换代")) {
            return "新品";
        }
        if (s.contains("扩产") || s.contains("产能") || s.contains("投产") || s.contains("开工")) {
            return "扩产";
        }
        return null;
    }

    /**
     * 公司名消歧：归一化后精确匹配优先，其次互为包含（容忍
     * 「宁德时代CATL」「宁德时代新能源科技股份有限公司」等写法），仍不命中视为名单外公司。
     */
    static Map<String, Object> resolveCompany(String companyName, List<Map<String, Object>> watchlist) {
        String target = normalize(companyName);
        if (target.isEmpty()) {
            return null;
        }
        // ① 名称精确命中
        for (Map<String, Object> c : watchlist) {
            if (normalize(blank((String) c.get("name"))).equals(target)) {
                return c;
            }
        }
        // ② 别名精确命中（如 宁德时代/CATL、特斯拉/Tesla、思格新能源/Sigenergy）
        for (Map<String, Object> c : watchlist) {
            for (String alias : aliasesOf(c)) {
                if (normalize(alias).equals(target)) {
                    return c;
                }
            }
        }
        // ③ 名称互为包含（短名 ≥4 字才参与，防误伤）
        for (Map<String, Object> c : watchlist) {
            String name = normalize(blank((String) c.get("name")));
            if (name.length() >= 4 && (target.contains(name) || name.contains(target))) {
                return c;
            }
        }
        // ④ 别名互为包含（短别名 ≥2 字，如 BYD/思格）
        for (Map<String, Object> c : watchlist) {
            for (String alias : aliasesOf(c)) {
                String a = normalize(alias);
                if (a.length() >= 2 && (target.contains(a) || a.contains(target))) {
                    return c;
                }
            }
        }
        return null;
    }

    /** ⑥ 标题相似度去重：归一化后相等或互为包含（较长一侧 ≥10 字，防短标题误伤） */
    static boolean isDuplicateTitle(String title, List<String> recentTitles) {
        String t = normalize(title);
        if (t.isEmpty()) {
            return false;
        }
        for (String recent : recentTitles) {
            String r = normalize(recent);
            if (r.isEmpty()) {
                continue;
            }
            if (t.equals(r) || ((t.contains(r) || r.contains(t)) && Math.min(t.length(), r.length()) >= 10)) {
                return true;
            }
        }
        return false;
    }

    static String clampImportance(String raw) {
        return raw != null && IMPORTANCES.contains(raw.trim()) ? raw.trim() : "P3";
    }

    /** 归一化：小写 + 剔除标点/空白，保留中英文与数字 */
    static String normalize(String s) {
        return s == null ? "" : NON_WORD.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    /* ---------------- ③ LLM prompt ---------------- */

    /** LLM 结构化输出契约（裸 ObjectMapper 反序列化，必须容忍未知字段） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtractionResult(List<ExtractedEvent> events, List<ExtractedProduct> products) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtractedEvent(
            String newsId,
            String companyName,
            String eventType,
            String title,
            String summary,
            Double capacityMwh,
            Double capacityKwh,
            Double capacityGwh,
            String region,
            String segment,
            String scenario,
            String importance,
            Double confidence,
            /** 本次新闻中该企业出现的其他写法/简称/英文名/股票代码（供别名自动学习） */
            List<String> companyAliases) {
    }

    /** LLM 抽取的产品/技术对标契约（产品与技术对标表数据源，容忍未知字段） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExtractedProduct(
            String newsId,
            String companyName,
            String productName,
            String productType,
            String segment,
            Double capacityValue,
            String capacityUnit,
            Double efficiencyPct,
            Double pricePerWh,
            String priceNote,
            String techRoute,
            String safetyPlan,
            String coreSellingPoint,
            String painPoint,
            String overallSolution,
            String valuePositioning,
            Double confidence) {
    }

    private String systemPrompt(List<Map<String, Object>> watchlist) {
        StringBuilder names = new StringBuilder();
        for (Map<String, Object> c : watchlist) {
            names.append("- ").append(c.get("name"));
            List<String> aliases = aliasesOf(c);
            if (!aliases.isEmpty()) {
                names.append("（别名/简称：").append(String.join("、", aliases)).append("）");
            }
            names.append('\n');
        }
        return """
                你是一名资深的储能行业情报分析师，任务是从新闻列表中识别「竞对动态」。

                跟踪名单（只抽取这些公司的动态，companyName 必须与名单写法完全一致）：
                %s
                事件类型限定六类：
                - 签约：与客户/政府/伙伴签署合作协议、框架协议、战略协议
                - 订单：获得供货订单、采购意向、中标外的商业合同
                - 中标：在招标/集采/竞标中获选
                - 出货：产品出货、批量交付、出货指引或业绩中的出货数据
                - 新品：新产品/新系统发布、产品迭代/升级/改版/换代（迭代类也归此类目）
                - 扩产：产能建设、工厂投产、基地开工、产能扩建

                判断规则：
                - 仅抽取与名单内公司直接相关的动态；与名单无关的新闻返回空数组 events: []
                - 一条新闻可抽取 0 到多条事件；不确定是否名单公司动态时宁可返回空
                - title 用不超过 40 字概括事件本身；summary 60-150 字基于原文事实撰写，禁止编造
                - capacityMwh/capacityGwh/capacityKwh：原文明确提到项目/产品/产能容量数值时，按原单位填入对应字段（GWh=吉瓦时、MWh=兆瓦时、kWh=千瓦时），未提到填 null；三者只填其一（后端会统一归一为 MWh）
                - segment：有容量时后端按容量阈值归类；无容量数字时按上下文判断细分（大储=电网侧/表前大型储能，工商储=工商业表后储能，户储=家庭储能），签约/MOU/框架协议无容量时也尽量按上下文判断，实在无法判断填 null
                - scenario：该事件的应用场景（独立储能|光伏配储|风电配储|微电网|备电|AIDC|其他），无法判断填 null
                - importance：P1=重大战略级动态（大额订单/重大发布/重大扩产），P2=较重要，P3=一般动态
                - confidence：判断该条确实是名单公司动态的置信度（0-1）
                - companyAliases：本次新闻中该名单公司出现的其他写法/简称/英文名/股票代码（如正文写"CATL""宁德时代新能源"，则 ["CATL","宁德时代新能源"]）；companyName 仍必须填名单内标准名；没有则填 []

                政府采购 / 招投标中标公告专项规则（如"中国政府采购网""公共资源交易中心""××中标公告/成交公告/竞得公示"）：
                - 相关性与降噪：只保留储能相关标的（储能系统/电池舱/储能电池/PCS/升压变流/储能 EPC 等）；医疗设备、建筑工程、办公采购等非储能标的直接忽略，返回空数组
                - 容量取数：优先从"标的信息"表格按「数量 × 单台容量」换算填入 capacityMwh（如 20 套 × 5MWh=100MWh）；或取正文/表格中的项目规模、采购总量、装机容量。仅有"中标金额/成交金额/合同额"而无容量信息时 capacity 填 null（金额不等同于容量）
                - 区域取数：region 取公告的"地域/所属地区"字段，或采购人（业主/招标人）所在省、市、国家名（如"山东省××局"→"山东"，"沙特电力公司"→"沙特"），无法判断填 null
                - 业主（采购人/招标人）信息用于辅助判定区域与事件归属，不单独输出字段

                产品/技术对标（products，供「产品与技术对标」表）——仅当新闻明确提及名单公司的具体产品/技术参数时输出，宁缺毋滥：
                - productName 必填（产品名，用原文写法）；companyName 必填（名单内公司名称原文）；newsId 照抄输入块
                - capacityValue/capacityUnit：产品容量数值及单位（MWh 或 kWh），未提及填 null
                - efficiencyPct：系统效率（0-100 的百分数值），未提及填 null
                - pricePerWh：产品/系统报价单价（元/Wh），仅当原文明确出现单价或报价口径（如"0.5元/Wh""0.6元每瓦时""$/kWh"等，$/kWh 按 1 美元≈7.2 元换算为元/Wh）时填数值；仅有总价/合同额/中标金额而无单价时不得折算，填 null
                - priceNote：价格口径说明（直流侧/交流侧、系统集成/电芯、含税与否等），未提及填 null
                - productType：产品形态（如 集装箱系统/一体柜），未知填 null
                - segment：大储|工商储|户储，无法判断填 null
                - techRoute/safetyPlan/coreSellingPoint/painPoint：技术路线/安全方案/核心卖点/解决的客户痛点，未提及填 null
                - overallSolution：整体解决方案（系统级交付/集成范围：如"直流侧系统集成+EPC交付""光储一体化方案""构网型全站方案"等），未提及填 null
                - valuePositioning：价值定位（面向的目标市场/客户群与差异化价值主张：如"面向北美高端户储市场，主打家庭自主备电"等），未提及填 null
                - confidence：判断该产品参数确实属于该名单公司的置信度（0-1）

                输出 JSON 对象，字段名严格按如下契约（不得省略/改名；newsId / companyName / eventType 与 productName 必填）：
                {"events": [{
                  "newsId": "照抄输入块中的 newsId 原文",
                  "companyName": "名单内的公司名称原文",
                  "eventType": "签约|订单|出货|新品|扩产|中标 之一",
                  "title": "不超过40字的事件标题",
                  "summary": "60-150字事件摘要",
                  "capacityMwh": null,
                  "capacityGwh": null,
                  "capacityKwh": null,
                  "region": "事件所在区域，未知填 null",
                  "segment": "大储|工商储|户储|null",
                  "scenario": "独立储能|光伏配储|风电配储|微电网|备电|AIDC|其他|null",
                  "importance": "P1|P2|P3",
                  "confidence": 0.9,
                  "companyAliases": []
                }],
                 "products": [{
                  "newsId": "照抄输入块中的 newsId 原文",
                  "companyName": "名单内的公司名称原文",
                  "productName": "产品名称原文",
                  "productType": "集装箱系统|一体柜|null",
                  "segment": "大储|工商储|户储|null",
                  "capacityValue": null,
                  "capacityUnit": "MWh|kWh|null",
                  "efficiencyPct": null,
                  "pricePerWh": null,
                  "priceNote": "价格口径，未知填 null",
                  "techRoute": "技术路线，未知填 null",
                  "safetyPlan": "安全方案，未知填 null",
                  "coreSellingPoint": "核心卖点，未知填 null",
                  "painPoint": "解决的客户痛点，未知填 null",
                  "overallSolution": "整体解决方案，未知填 null",
                  "valuePositioning": "价值定位，未知填 null",
                  "confidence": 0.9
                }]}
                与名单无关的新闻输出 {"events": [], "products": []}。
                """.formatted(names.toString());
    }

    private String userPrompt(LocalDate statDate, List<CpNews> batch, Map<String, String> bodies) {
        StringBuilder sb = new StringBuilder();
        sb.append("发布日期：").append(statDate).append("\n")
          .append("新闻条数：").append(batch.size()).append("\n\n");
        for (CpNews n : batch) {
            String body = bodies.getOrDefault(n.getArticleId(), "");
            String block = """
                    ---
                    newsId：%s
                    标题：%s
                    正文：%s
                    AI 摘要：%s
                    """.formatted(
                    n.getArticleId(),
                    blank(n.getTitle()),
                    truncate(body, props.getMaxBodyChars()),
                    truncate(blank(n.getSummary()), 200));
            sb.append(block);
        }
        return sb.toString();
    }

    /* ---------------- 数据访问 ---------------- */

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

    private CpNews newsById(String newsId) {
        if (newsId == null || newsId.isBlank()) {
            return null;
        }
        return newsMapper.selectById(newsId);
    }

    /** 记 ai_processing_log（operation=competitor_event_extract，非资讯级调用 newsId 置空） */
    private void recordLog(String status, String inputDigest, String error) {
        AiProcessingLog entry = new AiProcessingLog();
        entry.setNewsId(null);
        entry.setOperation("competitor_event_extract");
        entry.setProvider("llm-adapter");
        entry.setModel(llmProperties.getModel());
        entry.setStatus(status);
        entry.setInputDigest(inputDigest);
        entry.setErrorSummary(error != null ? truncate(error, ERROR_CHARS) : null);
        aiLogMapper.insert(entry);
    }

    /** 本次输入新闻指纹（有序去重 articleId 的 SHA-256，供审计） */
    private String inputDigest(List<CpNews> news) {
        String joined = String.join(",", new java.util.TreeSet<>(news.stream().map(CpNews::getArticleId).toList()));
        return UrlHashCalculator.sha256Hex(joined);
    }

    private ExtractionReport skipped(String reason) {
        return new ExtractionReport(null, true, 0, 0, 0, 0, 0, 0, 0, List.of(reason));
    }

    private static String blank(String s) {
        return s != null ? s : "";
    }

    /** 空串归一为 null（可选文本列不落空串） */
    private static String blankOrNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String truncate(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
