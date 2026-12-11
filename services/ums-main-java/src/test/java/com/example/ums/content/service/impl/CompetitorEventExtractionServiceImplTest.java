package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.ums.ai.mapper.AiLogMapper;
import com.example.ums.content.CompetitorExtractionProperties;
import com.example.ums.content.service.CompetitorEventExtractionService;
import com.example.ums.content.service.CompetitorEventExtractionService.ExtractionReport;
import com.example.ums.content.service.impl.CompetitorEventExtractionServiceImpl.ExtractedEvent;
import com.example.ums.content.service.impl.CompetitorEventExtractionServiceImpl.ExtractionResult;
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
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 竞对事件 AI 抽取管道核心逻辑单测（mock 全部依赖，不打 DB / 不调 LLM）。
 * 覆盖：六类归一化、细分阈值归类、公司名消歧、标题去重、低置信 PENDING、
 * 名单外公司丢弃、news_id 幂等缓存跳过、LLM 未配置 skipped。
 */
@ExtendWith(MockitoExtension.class)
class CompetitorEventExtractionServiceImplTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 30);

    @Mock
    private NewsMapper newsMapper;
    @Mock
    private NewsContentMapper newsContentMapper;
    @Mock
    private CompetitorMapper competitorMapper;
    @Mock
    private CompetitorEventMapper competitorEventMapper;
    @Mock
    private ProductSpecMapper productSpecMapper;
    @Mock
    private AiLogMapper aiLogMapper;
    @Mock
    private LlmAdapter llmAdapter;

    private LlmProperties llmProperties;
    private CompetitorExtractionProperties props;
    private CompetitorEventExtractionServiceImpl service;

    @BeforeEach
    void setUp() {
        // 纯单测无 MyBatis-Plus 运行时：手动初始化 CpNews 的 lambda 列缓存（LambdaQueryWrapper 用）
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), CpNews.class);
        llmProperties = new LlmProperties();
        llmProperties.setBaseUrl("https://llm.example/api");
        llmProperties.setApiKey("test-key");
        llmProperties.setModel("qwen4-max");
        props = new CompetitorExtractionProperties();
        service = new CompetitorEventExtractionServiceImpl(newsMapper, newsContentMapper,
                competitorMapper, competitorEventMapper, productSpecMapper, aiLogMapper, llmAdapter,
                llmProperties, props, new com.fasterxml.jackson.databind.ObjectMapper());
    }

    // ---------------- 纯逻辑 ----------------

    @Test
    void classifySegment_byCapacityThresholds() {
        assertEquals("大储", classify(event(null, null, null).capacityMwh(6.25).build()));
        assertEquals("大储", classify(event(null, null, null).capacityKwh(5000.0).build()));
        // 20-300kWh 工商储；300kWh-5MWh 缺口归工商储延伸口径
        assertEquals("工商储", classify(event(null, null, null).capacityKwh(100.0).build()));
        assertEquals("工商储", classify(event(null, null, null).capacityKwh(1200.0).build()));
        assertEquals("户储", classify(event(null, null, null).capacityKwh(10.0).build()));
        // 容量规则优先于 LLM 判断
        assertEquals("大储", classify(event(null, null, "工商储").capacityMwh(8.0).build()));
        // 无容量 → 采信 LLM 上下文判断；非法值置 null
        assertEquals("户储", classify(event(null, null, "户储").build()));
        assertNull(classify(event(null, null, "电站").build()));
        assertNull(classify(event(null, null, null).build()));
    }

    @Test
    void normalizeCategory_sixTypesAndVariants() {
        for (String c : List.of("签约", "订单", "出货", "新品", "扩产", "中标")) {
            assertEquals(c, CompetitorEventExtractionServiceImpl.normalizeCategory(c));
        }
        assertEquals("签约", CompetitorEventExtractionServiceImpl.normalizeCategory("战略合作协议"));
        assertEquals("新品", CompetitorEventExtractionServiceImpl.normalizeCategory("新品发布"));
        assertEquals("扩产", CompetitorEventExtractionServiceImpl.normalizeCategory("产能布局"));
        assertEquals("中标", CompetitorEventExtractionServiceImpl.normalizeCategory("集采中标"));
        assertEquals("出货", CompetitorEventExtractionServiceImpl.normalizeCategory("批量交付"));
        assertNull(CompetitorEventExtractionServiceImpl.normalizeCategory("融资"));
        assertNull(CompetitorEventExtractionServiceImpl.normalizeCategory(null));
    }

    @Test
    void normalizeScenario_enumAndVariants() {
        for (String s : List.of("独立储能", "光伏配储", "风电配储", "微电网", "备电", "AIDC", "其他")) {
            assertEquals(s, CompetitorEventExtractionServiceImpl.normalizeScenario(s));
        }
        assertEquals("AIDC", CompetitorEventExtractionServiceImpl.normalizeScenario("数据中心备电"));
        assertEquals("光伏配储", CompetitorEventExtractionServiceImpl.normalizeScenario("光伏侧配套储能"));
        assertEquals("风电配储", CompetitorEventExtractionServiceImpl.normalizeScenario("风力配储"));
        assertEquals("微电网", CompetitorEventExtractionServiceImpl.normalizeScenario("微网项目"));
        assertEquals("独立储能", CompetitorEventExtractionServiceImpl.normalizeScenario("电网侧独立项目"));
        assertEquals("其他", CompetitorEventExtractionServiceImpl.normalizeScenario("未知场景"));
        assertNull(CompetitorEventExtractionServiceImpl.normalizeScenario(null));
        assertNull(CompetitorEventExtractionServiceImpl.normalizeScenario("  "));
    }

    @Test
    void resolveCompany_exactThenContains() {
        List<Map<String, Object>> watchlist = List.of(
                Map.of("id", 1L, "name", "宁德时代"),
                Map.of("id", 2L, "name", "阳光电源"));
        assertEquals(1L, ((Number) CompetitorEventExtractionServiceImpl
                .resolveCompany("宁德时代", watchlist).get("id")).longValue());
        // 全称/带品牌别名：包含匹配（短名 ≥4 字才参与，防误伤）
        assertEquals(1L, ((Number) CompetitorEventExtractionServiceImpl
                .resolveCompany("宁德时代新能源科技股份有限公司", watchlist).get("id")).longValue());
        assertEquals(2L, ((Number) CompetitorEventExtractionServiceImpl
                .resolveCompany("阳光电源股份有限公司", watchlist).get("id")).longValue());
        assertNull(CompetitorEventExtractionServiceImpl.resolveCompany("华为数字能源", watchlist));
        assertNull(CompetitorEventExtractionServiceImpl.resolveCompany("  ", watchlist));
    }

    @Test
    void isDuplicateTitle_normalizedEqualOrContainment() {
        List<String> recent = List.of(
                "宁德时代发布第五代储能电芯，循环寿命突破15000次",
                "阳光电源中标沙特7.8GWh独立储能项目");
        // 归一化后相等（标点/空白/大小写差异）
        assertTrue(CompetitorEventExtractionServiceImpl.isDuplicateTitle(
                "宁德时代发布第五代储能电芯 循环寿命突破 15000 次！", recent));
        // 互为包含（较长一侧 ≥10 字）
        assertTrue(CompetitorEventExtractionServiceImpl.isDuplicateTitle(
                "快讯：阳光电源中标沙特7.8GWh独立储能项目", recent));
        // 不同事件不误伤
        assertFalse(CompetitorEventExtractionServiceImpl.isDuplicateTitle(
                "比亚迪在匈牙利建设首个海外储能系统集成工厂", recent));
        assertFalse(CompetitorEventExtractionServiceImpl.isDuplicateTitle("", recent));
    }

    @Test
    void clampImportance_defaultsToP3() {
        assertEquals("P1", CompetitorEventExtractionServiceImpl.clampImportance("P1"));
        assertEquals("P3", CompetitorEventExtractionServiceImpl.clampImportance("A"));
        assertEquals("P3", CompetitorEventExtractionServiceImpl.clampImportance(null));
    }

    @Test
    void resolveCompany_aliasHit() {
        List<Map<String, Object>> watchlist = List.of(
                Map.of("id", 1L, "name", "宁德时代", "aliases", "[\"CATL\",\"宁德时代新能源\"]"),
                Map.of("id", 4L, "name", "特斯拉", "aliases", "[\"Tesla\",\"Tesla Energy\"]"));
        // 别名精确命中（文本不含中文名）
        assertEquals(1L, companyId(CompetitorEventExtractionServiceImpl.resolveCompany("CATL", watchlist)));
        assertEquals(4L, companyId(CompetitorEventExtractionServiceImpl.resolveCompany("Tesla", watchlist)));
        // 别名包含命中（正文写法带后缀）
        assertEquals(4L, companyId(CompetitorEventExtractionServiceImpl
                .resolveCompany("Tesla Energy Inc.", watchlist)));
        // 无别名配置时纯别名不命中
        assertNull(CompetitorEventExtractionServiceImpl.resolveCompany("CATL",
                List.of(Map.of("id", 1L, "name", "宁德时代"))));
    }

    @Test
    void capacityMwhOf_gwhMwhKwhAndTextFallback() {
        // LLM 三单位归一为 MWh
        assertEquals(6.25d, cap(event(null, "订单", null).capacityMwh(6.25).build()), 1e-6);
        assertEquals(4000d, cap(event(null, "订单", null).capacityGwh(4.0).build()), 1e-6);
        assertEquals(1.5d, cap(event(null, "订单", null).capacityKwh(1500.0).build()), 1e-6);
        // LLM 全空 → 标题/摘要「数值+单位」正则兜底
        assertEquals(4000d, cap(new ExtractedEvent("a-1", "宁德时代", "签约", "签署 4GWh 供货协议",
                "覆盖2027年交付。", null, null, null, "欧洲", null, null, "P2", 0.9, null)), 1e-6);
        assertEquals(7800d, cap(new ExtractedEvent("a-1", "阳光电源", "中标", "中标沙特 7.8GWh 独立储能项目",
                null, null, null, null, "中东", null, null, "P1", 0.9, null)), 1e-6);
        // 无容量 → null
        assertNull(cap(event(null, "签约", null).build()));
    }

    @Test
    void classifySegment_gwhHitAndTextKeywordFallback() {
        // GWh 归一后按容量阈值归类（4GWh → 大储）
        assertEquals("大储", classify(event(null, "签约", null).capacityGwh(4.0).build()));
        // 无容量、无 LLM segment → 事件文本关键词兜底
        assertEquals("户储", classify(new ExtractedEvent("a-1", "思格新能源", "新品",
                "发布户用储能新品", null, null, null, null, null, null, null, "P1", 0.9, null)));
        assertEquals("工商储", classify(new ExtractedEvent("a-1", "阳光电源", "签约",
                "签署工商业储能合作协议", null, null, null, null, null, null, null, "P2", 0.9, null)));
        assertEquals("大储", classify(new ExtractedEvent("a-1", "阳光电源", "中标",
                "中标电网侧独立储能项目", null, null, null, null, null, null, null, "P1", 0.9, null)));
        // 仍无法判断 → null（由企业覆盖细分兜底）
        assertNull(classify(new ExtractedEvent("a-1", "宁德时代", "签约",
                "签署战略合作协议", null, null, null, null, null, null, null, "P2", 0.9, null)));
    }

    @Test
    void normalizeCategory_iterationVariants() {
        assertEquals("新品", CompetitorEventExtractionServiceImpl.normalizeCategory("产品迭代升级"));
        assertEquals("新品", CompetitorEventExtractionServiceImpl.normalizeCategory("技术迭代"));
        assertEquals("新品", CompetitorEventExtractionServiceImpl.normalizeCategory("三代产品换代"));
    }

    @Test
    void normalizeRegion_orderedAndExpanded() {
        assertEquals("中国", MarketQueryServiceImpl.normalizeRegion("江苏省苏州市"));
        assertEquals("沙特阿拉伯", MarketQueryServiceImpl.normalizeRegion("沙特"));
        // 长词优先：印度 / 印度尼西亚 不互串
        assertEquals("印度", MarketQueryServiceImpl.normalizeRegion("印度"));
        assertEquals("印度尼西亚", MarketQueryServiceImpl.normalizeRegion("印度尼西亚"));
        assertEquals("东南亚", MarketQueryServiceImpl.normalizeRegion("东南亚地区"));
        assertEquals("拉美", MarketQueryServiceImpl.normalizeRegion("南美市场"));
        assertEquals("未标注", MarketQueryServiceImpl.normalizeRegion(null));
        assertEquals("火星", MarketQueryServiceImpl.normalizeRegion("火星"));
    }

    // ---------------- 抽取流程 ----------------

    @Test
    void llmNotConfigured_skipped() {
        llmProperties.setApiKey("");
        ExtractionReport r = service.extractForLatest(false);
        assertTrue(r.skipped());
        verify(llmAdapter, never()).structured(anyString(), anyString(), any());
    }

    @Test
    void noNewsInDb_skipped() {
        when(newsMapper.selectOne(any())).thenReturn(null);
        ExtractionReport r = service.extractForLatest(false);
        assertTrue(r.skipped());
    }

    @Test
    void allNewsAlreadyExtracted_cachedHitZeroLlmCalls() {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        when(newsMapper.selectList(any())).thenReturn(new java.util.ArrayList<>(List.of(news("a-1"))));
        when(competitorEventMapper.countByNewsId("a-1")).thenReturn(1L);

        ExtractionReport r = service.extractForLatest(false);

        assertTrue(r.skipped());
        verify(llmAdapter, never()).structured(anyString(), anyString(), any());
    }

    @Test
    void extractionFlow_publishPendingDropAndDedup() {
        mockInputs(List.of("a-1"));
        when(llmAdapter.structured(anyString(), anyString(), eq(ExtractionResult.class)))
                .thenReturn(new ExtractionResult(List.of(
                        // ① 正常发布：高置信 + 6.25MWh → 大储 + 市场拓展（新品映射）
                        new ExtractedEvent("a-1", "宁德时代", "新品", "EnerC+ 6.25MWh 系统海外批量交付",
                                "完成海外首批批量交付。", 6.25, null, null, "欧洲", null, "独立储能", "P1", 0.9, null),
                        // ② 低置信 → PENDING 待人工确认
                        new ExtractedEvent("a-1", "宁德时代", "签约", "与欧洲能源集团签署供货协议",
                                "签署 4GWh 供货协议。", null, null, null, "欧洲", "大储", "AIDC", "P2", 0.4, null),
                        // ③ 名单外公司 → 丢弃
                        new ExtractedEvent("a-1", "华为数字能源", "订单", "获得储能订单", "获得订单。",
                                null, null, null, "国内", null, null, "P3", 0.8, null),
                        // ④ 标题与已有演示事件重复 → 去重
                        new ExtractedEvent("a-1", "阳光电源", "中标", "阳光电源中标沙特 7.8GWh 独立储能项目",
                                "中标沙特项目。", null, null, null, "中东", null, null, "P1", 0.9, null),
                        // ⑤ 六类之外的非法类型 → 丢弃
                        new ExtractedEvent("a-1", "宁德时代", "融资", "完成融资", "完成融资。",
                                null, null, null, null, null, null, "P3", 0.8, null)),
                        List.of()));

        ExtractionReport r = service.extractForLatest(false);

        assertFalse(r.skipped());
        assertEquals(1, r.newsScanned());
        assertEquals(2, r.inserted());
        assertEquals(1, r.pending());
        assertEquals(1, r.duplicates());
        assertEquals(1, r.noCompany());

        ArgumentCaptor<CpCompetitorEvent> captor = ArgumentCaptor.forClass(CpCompetitorEvent.class);
        verify(competitorEventMapper, times(2)).insert(captor.capture());
        List<CpCompetitorEvent> rows = captor.getAllValues();
        CpCompetitorEvent published = rows.stream()
                .filter(x -> "PUBLISHED".equals(x.getReviewStatus())).findFirst().orElseThrow();
        assertEquals(1L, published.getCompetitorId());
        assertEquals("新品发布", published.getEventType()); // 六类 → 页面五类映射
        assertEquals("新品", published.getEventCategory());
        assertEquals("大储", published.getSegment()); // 6.25MWh 阈值规则
        assertEquals("独立储能", published.getScenario()); // 应用场景归一化
        assertEquals("P1", published.getImportance());
        assertEquals(Integer.valueOf(0), published.getIsDemo());
        assertEquals("a-1", published.getNewsId());
        assertEquals("演示信源", published.getSourceName()); // 溯源 = 新闻信源

        CpCompetitorEvent pendingRow = rows.stream()
                .filter(x -> "PENDING".equals(x.getReviewStatus())).findFirst().orElseThrow();
        assertEquals("市场拓展", pendingRow.getEventType());
        assertEquals("大储", pendingRow.getSegment()); // LLM 上下文判断（无容量）
        assertEquals("AIDC", pendingRow.getScenario());

        verify(aiLogMapper).insert(any(com.example.ums.ai.model.AiProcessingLog.class));
    }

    @Test
    void mouNoCapacity_segmentFallsBackToCompanySegments() {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        when(newsMapper.selectList(any())).thenReturn(new java.util.ArrayList<>(List.of(news("a-1"))));
        when(competitorEventMapper.countByNewsId("a-1")).thenReturn(0L);
        when(competitorMapper.selectActiveCompetitors()).thenReturn(List.of(
                Map.of("id", 1L, "name", "宁德时代", "segments", "[\"大储\",\"工商储\"]")));
        when(newsContentMapper.selectBatchIds(any())).thenReturn(List.of(body("a-1")));
        when(competitorEventMapper.selectTitlesSince(any())).thenReturn(List.of());
        org.mockito.Mockito.lenient().when(newsMapper.selectById(anyString())).thenReturn(news("a-1"));
        when(llmAdapter.structured(anyString(), anyString(), eq(ExtractionResult.class)))
                .thenReturn(new ExtractionResult(List.of(
                        // MOU/框架协议：无容量、LLM 未判 segment → 企业覆盖细分兜底
                        new ExtractedEvent("a-1", "宁德时代", "签约", "与欧洲能源集团签署战略合作备忘录",
                                "双方就储能合作达成意向。", null, null, null, "欧洲", null, null, "P2", 0.9, null)),
                        List.of()));

        ExtractionReport r = service.extractForLatest(false);

        assertEquals(1, r.inserted());
        ArgumentCaptor<CpCompetitorEvent> captor = ArgumentCaptor.forClass(CpCompetitorEvent.class);
        verify(competitorEventMapper).insert(captor.capture());
        CpCompetitorEvent row = captor.getValue();
        assertEquals("大储", row.getSegment()); // 企业 segments 兜底
        assertEquals("欧洲", row.getRegion());
        assertEquals("签约", row.getEventCategory());
    }

    @Test
    void learnAliases_fromArticle_persistsDedupedAliases() {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        when(newsMapper.selectList(any())).thenReturn(new java.util.ArrayList<>(List.of(news("a-1"))));
        when(competitorEventMapper.countByNewsId("a-1")).thenReturn(0L);
        when(competitorMapper.selectActiveCompetitors()).thenReturn(List.of(
                Map.of("id", 1L, "name", "宁德时代", "aliases", "[\"宁德时代新能源\"]")));
        when(newsContentMapper.selectBatchIds(any())).thenReturn(List.of(body("a-1")));
        when(competitorEventMapper.selectTitlesSince(any())).thenReturn(List.of());
        org.mockito.Mockito.lenient().when(newsMapper.selectById(anyString())).thenReturn(news("a-1"));
        when(llmAdapter.structured(anyString(), anyString(), eq(ExtractionResult.class)))
                .thenReturn(new ExtractionResult(List.of(
                        new ExtractedEvent("a-1", "宁德时代", "签约", "CATL 与欧洲客户签署供货协议",
                                "CATL 将供应储能系统。", null, null, null, "欧洲", "大储", null, "P2", 0.9,
                                List.of("CATL", "宁德时代新能源", "catl"))),
                        List.of()));

        service.extractForLatest(false);

        // 新别名 CATL 归一后并入；重复写法（catl）与已存在别名（宁德时代新能源）不重复写入
        ArgumentCaptor<String> aliasesCaptor = ArgumentCaptor.forClass(String.class);
        verify(competitorMapper).updateAliases(eq(1L), aliasesCaptor.capture());
        assertTrue(aliasesCaptor.getValue().contains("CATL"));
        assertTrue(aliasesCaptor.getValue().contains("宁德时代新能源"));
    }

    @Test
    void llmCallFails_batchIsolated_zeroInserts() {
        mockInputs(List.of("a-1"));
        when(llmAdapter.structured(anyString(), anyString(), eq(ExtractionResult.class)))
                .thenThrow(new IllegalStateException("LLM 调用失败"));

        ExtractionReport r = service.extractForLatest(false);

        assertFalse(r.skipped());
        assertEquals(1, r.failedCalls());
        assertEquals(0, r.inserted());
        verify(competitorEventMapper, never()).insert(any(CpCompetitorEvent.class));
    }

    // ---------------- 布线 ----------------

    /** 模拟：最新发布日 1 条新闻（未抽取过）+ 名单 2 家 + 正文 + 去重基准标题 */
    private void mockInputs(List<String> newsIds) {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        List<CpNews> newsList = newsIds.stream().map(this::news).toList();
        when(newsMapper.selectList(any())).thenReturn(new java.util.ArrayList<>(newsList));
        when(competitorEventMapper.countByNewsId(anyString())).thenReturn(0L);
        when(competitorMapper.selectActiveCompetitors()).thenReturn(List.of(
                Map.of("id", 1L, "name", "宁德时代"),
                Map.of("id", 2L, "name", "阳光电源")));
        when(newsContentMapper.selectBatchIds(any())).thenReturn(newsIds.stream()
                .map(id -> {
                    CpNewsContent c = new CpNewsContent();
                    c.setNewsId(id);
                    c.setBody("正文内容");
                    return c;
                }).toList());
        // 去重基准：含一条演示事件标题（供重复用例命中）
        when(competitorEventMapper.selectTitlesSince(any()))
                .thenReturn(List.of("阳光电源中标沙特7.8GWh独立储能项目"));
        // 溯源来源（仅正常发布路径会走到 selectById，失败用例下为多余打桩 → lenient）
        org.mockito.Mockito.lenient().when(newsMapper.selectById(anyString())).thenReturn(news(newsIds.get(0)));
    }

    private CpNews newsOf(LocalDate date) {
        CpNews n = new CpNews();
        n.setPublishDate(date);
        return n;
    }

    private CpNews news(String articleId) {
        CpNews n = new CpNews();
        n.setArticleId(articleId);
        n.setPublishDate(DATE);
        n.setTitle("测试新闻标题 " + articleId);
        n.setSourceName("演示信源");
        return n;
    }

    private CpNewsContent body(String newsId) {
        CpNewsContent c = new CpNewsContent();
        c.setNewsId(newsId);
        c.setBody("正文内容");
        return c;
    }

    private static String classify(ExtractedEvent ev) {
        return CompetitorEventExtractionServiceImpl.classifySegment(ev);
    }

    private static Double cap(ExtractedEvent ev) {
        return CompetitorEventExtractionServiceImpl.capacityMwhOf(ev);
    }

    private static long companyId(Map<String, Object> company) {
        return ((Number) company.get("id")).longValue();
    }

    /** ExtractedEvent 不可变 record 的流式构造器（测试辅助） */
    private static final class ExtractedEventBuilder {
        private String newsId = "a-1";
        private String companyName;
        private String eventType;
        private String title = "测试事件标题";
        private String summary;
        private Double capacityMwh;
        private Double capacityKwh;
        private Double capacityGwh;
        private String region;
        private String segment;
        private String scenario;
        private String importance;
        private Double confidence;
        private List<String> companyAliases;

        private ExtractedEventBuilder(String companyName, String eventType, String segment) {
            this.companyName = companyName;
            this.eventType = eventType;
            this.segment = segment;
        }

        ExtractedEventBuilder capacityMwh(Double v) { this.capacityMwh = v; return this; }
        ExtractedEventBuilder capacityKwh(Double v) { this.capacityKwh = v; return this; }
        ExtractedEventBuilder capacityGwh(Double v) { this.capacityGwh = v; return this; }
        ExtractedEventBuilder companyAliases(List<String> v) { this.companyAliases = v; return this; }

        ExtractedEvent build() {
            return new ExtractedEvent(newsId, companyName, eventType, title, summary,
                    capacityMwh, capacityKwh, capacityGwh, region, segment, scenario, importance, confidence,
                    companyAliases);
        }
    }

    private static ExtractedEventBuilder event(String newsId, String eventType, String segment) {
        return new ExtractedEventBuilder("宁德时代", eventType, segment);
    }
}
