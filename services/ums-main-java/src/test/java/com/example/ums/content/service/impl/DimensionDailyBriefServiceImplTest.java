package com.example.ums.content.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 维度每日综述核心逻辑单测（mock 全部依赖，不打 DB / 不调 LLM）。
 * 覆盖：缓存命中零调用、force 重生成、失败隔离、clamp、getBrief 各态、skipped。
 */
@ExtendWith(MockitoExtension.class)
class DimensionDailyBriefServiceImplTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 19);
    private static final String DIM = "政策与合规";

    @Mock
    private NewsMapper newsMapper;
    @Mock
    private NewsAnalysisMapper newsAnalysisMapper;
    @Mock
    private AnalysisDailyMapper analysisDailyMapper;
    @Mock
    private AiLogMapper aiLogMapper;
    @Mock
    private LlmAdapter llmAdapter;

    private LlmProperties llmProperties;
    private AnalysisBriefProperties briefProperties;
    private DimensionDailyBriefServiceImpl service;

    @BeforeEach
    void setUp() {
        // 纯单测无 MyBatis-Plus 运行时：手动初始化 CpNews 的 lambda 列缓存（LambdaQueryWrapper 用）
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), CpNews.class);
        llmProperties = new LlmProperties();
        llmProperties.setBaseUrl("https://llm.example/api");
        llmProperties.setApiKey("test-key");
        llmProperties.setModel("qwen4-max");
        briefProperties = new AnalysisBriefProperties();
        service = new DimensionDailyBriefServiceImpl(newsMapper, newsAnalysisMapper,
                analysisDailyMapper, aiLogMapper, llmAdapter, llmProperties,
                briefProperties, new ObjectMapper());
    }

    // ---------------- generateForLatest ----------------

    @Test
    void llmNotConfigured_skipped() {
        llmProperties.setApiKey("");
        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);
        assertTrue(r.skipped());
        assertEquals(0, r.generated());
        verify(llmAdapter, never()).structured(anyString(), anyString(), any());
    }

    @Test
    void noNewsInDb_skipped() {
        when(newsMapper.selectOne(any())).thenReturn(null);
        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);
        assertTrue(r.skipped());
        verify(llmAdapter, never()).structured(anyString(), anyString(), any());
    }

    @Test
    void digestUnchangedAndSuccessRow_cachedHitZeroLlmCalls() {
        mockSingleDimensionNews();
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM))
                .thenReturn(successRow(DIM, digestOf("a-1")));

        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);

        assertFalse(r.skipped());
        assertEquals(1, r.cached());
        assertEquals(0, r.generated());
        verify(llmAdapter, never()).structured(anyString(), anyString(), any());
        verify(analysisDailyMapper, never()).upsert(any());
    }

    @Test
    void force_regeneratesDespiteCache() {
        mockSingleDimensionNews();
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM))
                .thenReturn(successRow(DIM, digestOf("a-1")));
        mockLlmOutput(brief("导语", List.of("洞察一"), List.of("关注一")));

        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(true);

        assertEquals(1, r.generated());
        assertEquals(0, r.cached());
        verify(llmAdapter).structured(anyString(), anyString(), any());
        ArgumentCaptor<CpAnalysisDaily> captor = ArgumentCaptor.forClass(CpAnalysisDaily.class);
        verify(analysisDailyMapper).upsert(captor.capture());
        assertEquals("SUCCESS", captor.getValue().getStatus());
        assertEquals("导语", captor.getValue().getSummary());
    }

    @Test
    void changedDigest_regenerates() {
        mockSingleDimensionNews();
        // 已有行 digest 与当前输入不一致（同日新增了新闻）
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM))
                .thenReturn(successRow(DIM, digestOf("old-id")));
        mockLlmOutput(brief("新导语", List.of("洞察"), List.of("关注")));

        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);

        assertEquals(1, r.generated());
        verify(llmAdapter).structured(anyString(), anyString(), any());
    }

    @Test
    void oneDimensionFails_othersStillGenerated_failedIsolated() {
        // 政策与合规 + 市场规模与趋势 各一条新闻
        CpNews n1 = news("a-1", DIM);
        CpNews n2 = news("b-1", "市场规模与趋势");
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        when(newsMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(n1, n2)));
        when(newsAnalysisMapper.selectBatchIds(any())).thenReturn(List.of(
                analysis("a-1", DIM, 80), analysis("b-1", "市场规模与趋势", 70)));
        when(analysisDailyMapper.selectByDateDimension(eq(DATE), any())).thenReturn(null);
        // 政策与合规 抛异常，市场规模与趋势 正常返回
        when(llmAdapter.structured(anyString(), contains("分析维度：政策与合规"), any()))
                .thenThrow(new IllegalStateException("LLM 调用失败"));
        when(llmAdapter.structured(anyString(), contains("分析维度：市场规模与趋势"), any()))
                .thenReturn(brief("市场导语", List.of("洞察"), List.of("关注")));

        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);

        assertEquals(1, r.generated());
        assertEquals(1, r.failed());
        assertEquals(2, r.emptyDimensions());
        // 两个维度都只有无行 → SUCCESS 与 FAILED 各 upsert 一行
        ArgumentCaptor<CpAnalysisDaily> captor = ArgumentCaptor.forClass(CpAnalysisDaily.class);
        verify(analysisDailyMapper, org.mockito.Mockito.times(2)).upsert(captor.capture());
        List<CpAnalysisDaily> rows = captor.getAllValues();
        assertEquals(1, rows.stream().filter(x -> "SUCCESS".equals(x.getStatus())).count());
        assertEquals(1, rows.stream().filter(x -> "FAILED".equals(x.getStatus())).count());
        // 成功 + 失败各记一条 ai_processing_log
        verify(aiLogMapper, org.mockito.Mockito.times(2)).insert(any(AiProcessingLog.class));
    }

    @Test
    void failure_doesNotOverwriteExistingSuccessRow() {
        mockSingleDimensionNews();
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM))
                .thenReturn(successRow(DIM, "different-digest"));
        when(llmAdapter.structured(anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("LLM 调用失败"));

        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);

        assertEquals(1, r.failed());
        // 已有行不覆盖：不 upsert FAILED
        verify(analysisDailyMapper, never()).upsert(any());
    }

    @Test
    void llmOutputClamped_toFiveInsightsAndFourFocusItems() {
        mockSingleDimensionNews();
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM)).thenReturn(null);
        List<String> insights = List.of("一", "二", "三", "四", "五", "六", "七");
        List<String> focus = List.of("甲", "乙", "丙", "丁", "戊");
        mockLlmOutput(brief("导语", insights, focus));

        service.generateForLatest(false);

        ArgumentCaptor<CpAnalysisDaily> captor = ArgumentCaptor.forClass(CpAnalysisDaily.class);
        verify(analysisDailyMapper).upsert(captor.capture());
        CpAnalysisDaily row = captor.getValue();
        assertEquals(5, parseList(row.getKeyInsights()).size());
        assertEquals(4, parseList(row.getFocusItems()).size());
        assertEquals(1, row.getNewsCount());
        assertEquals("qwen4-max", row.getAiModel());
        assertNotNull(row.getGeneratedAt());
    }

    @Test
    void blankSummary_treatedAsFailure() {
        mockSingleDimensionNews();
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM)).thenReturn(null);
        mockLlmOutput(brief("  ", List.of("洞察"), List.of("关注")));

        DimensionDailyBriefService.GenerationReport r = service.generateForLatest(false);

        assertEquals(1, r.failed());
        assertEquals(0, r.generated());
        verify(analysisDailyMapper).upsert(any()); // FAILED 行（无已有行时插入）
    }

    // ---------------- getBrief ----------------

    @Test
    void getBrief_noData_returnsNull() {
        when(newsMapper.selectOne(any())).thenReturn(null);
        assertNull(service.getBrief(DIM));
    }

    @Test
    void getBrief_failedRow_returnsNull() {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        CpAnalysisDaily row = new CpAnalysisDaily();
        row.setStatDate(DATE);
        row.setDimension(DIM);
        row.setStatus("FAILED");
        row.setSummary("x");
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM)).thenReturn(row);
        assertNull(service.getBrief(DIM));
    }

    @Test
    void getBrief_successRow_returnsDto() {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        when(analysisDailyMapper.selectByDateDimension(DATE, DIM))
                .thenReturn(successRow(DIM, digestOf("a-1")));

        DailyBriefDto brief = service.getBrief(DIM);

        assertNotNull(brief);
        assertEquals(DATE, brief.date());
        assertEquals("导语", brief.summary());
        assertEquals(1, brief.keyInsights().size());
        assertEquals(1, brief.focusItems().size());
        assertEquals(3, brief.newsCount());
        assertEquals("qwen4-max", brief.aiModel());
    }

    @Test
    void getBrief_invalidDimension_returnsNull() {
        assertNull(service.getBrief("不存在的维度"));
    }

    // ---------------- 公共构造 ----------------

    /** 最新发布日一条政策与合规新闻（analysis 含维度/评分） */
    private void mockSingleDimensionNews() {
        when(newsMapper.selectOne(any())).thenReturn(newsOf(DATE));
        CpNews n = news("a-1", DIM);
        when(newsMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(n)));
        when(newsAnalysisMapper.selectBatchIds(any()))
                .thenReturn(List.of(analysis("a-1", DIM, 85)));
    }

    private void mockLlmOutput(DimensionDailyBriefServiceImpl.DimensionBriefResult result) {
        when(llmAdapter.structured(anyString(), anyString(), any())).thenReturn(result);
    }

    /** 构造完整五字段输出（V15 起 judgment/focusItems/actions 必填非空才判 SUCCESS） */
    private DimensionDailyBriefServiceImpl.DimensionBriefResult brief(
            String summary, List<String> insights, List<String> focus) {
        return new DimensionDailyBriefServiceImpl.DimensionBriefResult(
                summary, "态势判断：总体稳中向好", insights, focus, List.of("建议重点跟踪储能竞对动态"));
    }

    private CpNews newsOf(LocalDate date) {
        CpNews n = new CpNews();
        n.setArticleId("latest");
        n.setPublishDate(date);
        return n;
    }

    private CpNews news(String articleId, String dimension) {
        CpNews n = new CpNews();
        n.setArticleId(articleId);
        n.setTitle("标题-" + articleId);
        n.setPublishDate(DATE);
        n.setSummary("摘要内容");
        return n;
    }

    private CpNewsAnalysis analysis(String articleId, String dimension, int score) {
        CpNewsAnalysis a = new CpNewsAnalysis();
        a.setNewsId(articleId);
        a.setDimension(dimension);
        a.setRegion("中国");
        a.setImportanceScore(score);
        a.setCoreViews("[\"观点1\"]");
        a.setImpact("影响");
        a.setOpportunity("机会");
        return a;
    }

    private CpAnalysisDaily successRow(String dimension, String digest) {
        CpAnalysisDaily row = new CpAnalysisDaily();
        row.setStatDate(DATE);
        row.setDimension(dimension);
        row.setStatus("SUCCESS");
        row.setSummary("导语");
        row.setKeyInsights("[\"洞察一\"]");
        row.setFocusItems("[\"关注一\"]");
        row.setNewsCount(3);
        row.setSourceDigest(digest);
        row.setAiModel("qwen4-max");
        return row;
    }

    /** 与实现一致的 digest：articleId 有序集合 join(",") 的 SHA-256 */
    private String digestOf(String... articleIds) {
        return UrlHashCalculator.sha256Hex(String.join(",", new TreeSet<>(List.of(articleIds))));
    }

    private List<String> parseList(String json) {
        try {
            return new ObjectMapper().readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
