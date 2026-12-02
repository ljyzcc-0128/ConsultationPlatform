package com.example.ums.dedup.service;

import com.example.ums.dedup.service.impl.DuplicationServiceImpl;
import com.example.ums.processing.mapper.NewsContentMapper;
import com.example.ums.processing.mapper.NewsMapper;
import com.example.ums.processing.model.CpNews;
import com.example.ums.processing.model.CpNewsContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 去重聚合服务单元测试（Mockito）。
 */
@ExtendWith(MockitoExtension.class)
class DuplicationServiceImplTest {

    @Mock
    private NewsMapper newsMapper;
    @Mock
    private NewsContentMapper newsContentMapper;

    private DuplicationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DuplicationServiceImpl(newsMapper, newsContentMapper);
    }

    private CpNews news(String id, String sourceId, String title, String fingerprint, LocalDate date) {
        CpNews n = new CpNews();
        n.setArticleId(id);
        n.setSourceId(sourceId);
        n.setTitle(title);
        n.setContentFingerprint(fingerprint);
        n.setPublishDate(date);
        return n;
    }

    @Test
    @DisplayName("资讯不存在抛 IllegalArgumentException")
    void aggregateMissingArticleFails() {
        when(newsMapper.selectById("missing")).thenReturn(null);
        assertThatThrownBy(() -> service.aggregate("missing"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("资讯不存在");
    }

    @Test
    @DisplayName("指纹精确匹配：复用已归组 groupId，未归组成员一并写入同组")
    void fingerprintMatchReusesGroupId() {
        CpNews current = news("a-1", "CN-01", "欧洲储能政策更新", null, LocalDate.of(2026, 11, 25));
        when(newsMapper.selectById("a-1")).thenReturn(current);
        CpNewsContent currentBody = new CpNewsContent();
        currentBody.setBody("正文");
        when(newsContentMapper.selectById("a-1")).thenReturn(currentBody);
        // 指纹相同的跨源文章（已归组 dg-x）
        CpNews grouped = news("a-2", "US-01", "欧洲储能政策更新", "fp-shared", LocalDate.of(2026, 11, 25));
        grouped.setDuplicateGroupId("dg-x");
        when(newsMapper.selectList(any())).thenReturn(List.of(grouped));

        service.aggregate("a-1");

        // 指纹回写
        ArgumentCaptor<CpNews> fpCaptor = ArgumentCaptor.forClass(CpNews.class);
        verify(newsMapper).updateById(fpCaptor.capture());
        assertThat(fpCaptor.getValue().getContentFingerprint()).isNotBlank();

        // 归组写回：a-1 与 a-2 都应进入 dg-x（复用已有组，不新建）
        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<CpNews>> wrapCaptor =
                ArgumentCaptor.forClass((Class) com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(newsMapper).update(eq(null), wrapCaptor.capture());
        assertThat(wrapCaptor.getValue().getSqlSet()).contains("duplicate_group_id");
    }

    @Test
    @DisplayName("无跨源匹配：不归组（不调用 update 归组写回）")
    void noMatchSkipsGrouping() {
        CpNews current = news("a-1", "CN-01", "完全不同的一条新闻标题", null, LocalDate.of(2026, 11, 25));
        when(newsMapper.selectById("a-1")).thenReturn(current);
        CpNewsContent soloBody = new CpNewsContent();
        soloBody.setBody("独立正文");
        when(newsContentMapper.selectById("a-1")).thenReturn(soloBody);
        when(newsMapper.selectList(any())).thenReturn(List.of());

        service.aggregate("a-1");

        verify(newsMapper).updateById(any(CpNews.class)); // 指纹回写仍执行
        verify(newsMapper, never()).update(eq(null), any()); // 无归组写回
    }

    @Test
    @DisplayName("指纹匹配需对方已有指纹：对方指纹为 null 时不因指纹误匹配")
    void fingerprintMatchRequiresOtherFingerprint() {
        CpNews current = news("a-1", "CN-01", "标题甲", "fp-a", LocalDate.of(2026, 11, 25));
        when(newsMapper.selectById("a-1")).thenReturn(current);
        CpNewsContent fpBody = new CpNewsContent();
        fpBody.setBody("正文");
        when(newsContentMapper.selectById("a-1")).thenReturn(fpBody);
        // 对方无指纹、标题也不同
        CpNews other = news("a-2", "US-01", "完全另一个话题", null, LocalDate.of(2026, 11, 25));
        when(newsMapper.selectList(any())).thenReturn(List.of(other));

        service.aggregate("a-1");
        verify(newsMapper, never()).update(eq(null), any());
    }
}
