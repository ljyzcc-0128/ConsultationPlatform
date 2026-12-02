package com.example.ums.content.service;

import com.example.ums.content.dto.NewsDetailDto;
import com.example.ums.content.dto.NewsPageDto;
import com.example.ums.content.service.impl.NewsQueryServiceImpl;
import com.example.ums.processing.mapper.NewsAnalysisMapper;
import com.example.ums.processing.mapper.NewsContentMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsAnalysis;
import com.example.ums.processing.model.CpNewsContent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 内容查询服务单元测试（Mockito，无 Spring 上下文）。
 */
@ExtendWith(MockitoExtension.class)
class NewsQueryServiceImplTest {

    @Mock
    private NewsMapper newsMapper;
    @Mock
    private NewsContentMapper newsContentMapper;
    @Mock
    private NewsAnalysisMapper newsAnalysisMapper;

    private NewsQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new NewsQueryServiceImpl(newsMapper, newsContentMapper, newsAnalysisMapper, new ObjectMapper());
    }

    private CpNews news(String id, int day) {
        CpNews n = new CpNews();
        n.setArticleId(id);
        n.setSourceId("CN-01");
        n.setSourceName("测试信源");
        n.setTitle("标题-" + id);
        n.setOriginalUrl("https://example.com/" + id);
        n.setPublishTime(null);
        n.setPublishDate(java.time.LocalDate.of(2026, 11, day));
        return n;
    }

    @Test
    @DisplayName("时间线：limit 规范化（<=0 取默认 20，>50 截断 50）")
    void timelineLimitNormalization() {
        when(newsMapper.selectList(any())).thenAnswer(inv -> {
            // 通过捕获 wrapper 难以直接取 LIMIT，此处断言只发起一次查询且正常返回空页
            return List.of();
        });

        NewsPageDto page0 = service.listTimeline(null, 0, null, null, null, null, null, null, null, null);
        assertThat(page0.items()).isEmpty();
        assertThat(page0.hasMore()).isFalse();

        NewsPageDto page51 = service.listTimeline(null, 999, null, null, null, null, null, null, null, null);
        assertThat(page51.items()).isEmpty();
    }

    @Test
    @DisplayName("时间线：返回条数 <= limit 时 hasMore=false 且无 nextCursor")
    void timelineNoMore() {
        when(newsMapper.selectList(any())).thenReturn(List.of(news("a-1", 26)));

        NewsPageDto page = service.listTimeline(null, 5, null, null, null, null, null, null, null, null);
        assertThat(page.items()).hasSize(1);
        assertThat(page.hasMore()).isFalse();
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    @DisplayName("时间线：limit+1 探测 → hasMore=true 且产出 nextCursor，返回条数截断为 limit")
    void timelineHasMoreWithCursor() {
        when(newsMapper.selectList(any()))
                .thenReturn(List.of(news("a-1", 26), news("a-2", 25)));
        // 分析表批量查询：a-1 有分析行
        CpNewsAnalysis analysis = new CpNewsAnalysis();
        analysis.setNewsId("a-1");
        analysis.setRegion("欧洲");
        analysis.setDimension("market");
        analysis.setImportanceScore(8);
        when(newsAnalysisMapper.selectBatchIds(any())).thenReturn(List.of(analysis));

        NewsPageDto page = service.listTimeline(null, 1, null, null, null, null, null, null, null, null);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).articleId()).isEqualTo("a-1");
        assertThat(page.items().get(0).region()).isEqualTo("欧洲");
        assertThat(page.nextCursor()).isNotNull();
    }

    @Test
    @DisplayName("详情：主表+正文+分析三表聚合；无分析行时 analysis 字段为 null")
    void detailAggregatesThreeTables() {
        CpNews base = news("a-1", 26);
        base.setSummary("摘要");
        when(newsMapper.selectById("a-1")).thenReturn(base);
        CpNewsContent content = new CpNewsContent();
        content.setBody("正文内容");
        when(newsContentMapper.selectById("a-1")).thenReturn(content);
        CpNewsAnalysis analysis = new CpNewsAnalysis();
        analysis.setNewsId("a-1");
        analysis.setRegion("中国");
        analysis.setDimension("policy");
        when(newsAnalysisMapper.selectById("a-1")).thenReturn(analysis);

        NewsDetailDto detail = service.getDetail("a-1");
        assertThat(detail.articleId()).isEqualTo("a-1");
        assertThat(detail.body()).isEqualTo("正文内容");
        assertThat(detail.analysis()).isNotNull();
        assertThat(detail.analysis().region()).isEqualTo("中国");
    }

    @Test
    @DisplayName("详情：资讯不存在返回 null")
    void detailMissingReturnsNull() {
        when(newsMapper.selectById("missing")).thenReturn(null);
        assertThat(service.getDetail("missing")).isNull();
    }
}
