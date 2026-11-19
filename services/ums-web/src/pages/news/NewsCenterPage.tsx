import { useCallback, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Button, Empty, Input } from 'antd';
import {
  ExportOutlined,
  FileTextOutlined,
  LinkOutlined,
  RobotOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import {
  AI_NEWS_DIMENSIONS,
  AI_NEWS_ITEMS,
  AI_NEWS_REGIONS,
  NEWS_THUMB_URL,
  type AiNewsItem,
  type Dimension,
  type Region,
} from './newsData';
import { EmptyState } from '../../components/EmptyState';
import { HighlightText } from '../../components/HighlightText';

/**
 * 资讯中心（设计稿 v2）：不直接展示全量信源原始数据，
 * 资讯内容为 AI 结合采集信源分析提炼生成（newsData 占位，业务方后续调整），
 * 页面统一标注「AI 生成」。筛选 / 搜索为纯客户端过滤。
 */
export function NewsCenterPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const keyword = searchParams.get('q') ?? '';
  const region = (searchParams.get('region') ?? '全部') as Region;
  const dimension = (searchParams.get('dim') ?? '全部') as Dimension;

  const [keywordInput, setKeywordInput] = useState(keyword);

  const updateParam = useCallback(
    (key: string, value: string | null) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          if (value && value !== '全部') next.set(key, value);
          else next.delete(key);
          return next;
        },
        { replace: true },
      );
    },
    [setSearchParams],
  );

  /** 搜索 + 区域 + 维度客户端过滤（AI 生成数据集） */
  const filtered = useMemo(() => {
    const k = keyword.trim().toLowerCase();
    return AI_NEWS_ITEMS.filter((item) => {
      if (region !== '全部' && item.region !== region) return false;
      if (dimension !== '全部' && !item.dimensions.includes(dimension)) return false;
      if (k) {
        const haystack = `${item.title} ${item.summary} ${item.sourceName}`.toLowerCase();
        if (!haystack.includes(k)) return false;
      }
      return true;
    });
  }, [keyword, region, dimension]);

  const [selectedId, setSelectedId] = useState<string | null>(null);
  const currentId = filtered.some((i) => i.articleId === selectedId)
    ? selectedId
    : (filtered[0]?.articleId ?? null);
  const detail: AiNewsItem | null = filtered.find((i) => i.articleId === currentId) ?? null;

  return (
    <>
      {/* 搜索框 + 蓝色搜索按钮 */}
      <div className="news-toolbar">
        <Input
          allowClear
          size="large"
          prefix={<SearchOutlined style={{ color: '#8a97ad' }} />}
          placeholder="搜索资讯标题、关键词、公司、项目等"
          value={keywordInput}
          onChange={(e) => setKeywordInput(e.target.value)}
          onPressEnter={() => updateParam('q', keywordInput.trim() || null)}
          data-testid="news-search"
        />
        <Button
          size="large"
          type="primary"
          className="news-search-btn"
          onClick={() => updateParam('q', keywordInput.trim() || null)}
        >
          搜索
        </Button>
      </div>

      {/* 两行 pill 筛选：区域 / 维度 */}
      <div className="pill-rows">
        <div className="pill-row">
          <span className="pill-row-label">区域</span>
          {AI_NEWS_REGIONS.map((r) => (
            <button
              key={r}
              type="button"
              className={`pill ${region === r ? 'active' : ''}`}
              onClick={() => updateParam('region', r)}
            >
              {r}
            </button>
          ))}
        </div>
        <div className="pill-row">
          <span className="pill-row-label">维度</span>
          {AI_NEWS_DIMENSIONS.map((d) => (
            <button
              key={d}
              type="button"
              className={`pill ${dimension === d ? 'active' : ''}`}
              onClick={() => updateParam('dim', d)}
            >
              {d}
            </button>
          ))}
        </div>
      </div>

      {/* master-detail：左列表 + 右详情 */}
      {filtered.length === 0 ? (
        <EmptyState
          title="没有符合条件的资讯"
          description="当前搜索 / 筛选条件下没有匹配的 AI 分析资讯，可尝试更换关键词或放宽筛选。"
        />
      ) : (
        <div className="news-layout">
          {/* 左：AI 生成资讯列表（约 40% 宽） */}
          <div className="news-list-pane" data-testid="news-list">
            <div className="ai-tag" style={{ alignSelf: 'flex-start', marginBottom: 2 }}>
              <RobotOutlined /> AI 分析生成 · {filtered.length} 条
            </div>
            {filtered.map((item) => (
              <div
                key={item.articleId}
                className={`news-item ${item.articleId === currentId ? 'active' : ''}`}
                role="button"
                tabIndex={0}
                onClick={() => setSelectedId(item.articleId)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    setSelectedId(item.articleId);
                  }
                }}
              >
                <div className="news-item-top">
                  <img className="news-thumb" src={NEWS_THUMB_URL} alt="" loading="lazy" />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div className="news-item-title">
                      <HighlightText text={item.title} keyword={keyword} />
                    </div>
                    <div className="news-item-summary">
                      <HighlightText text={item.summary} keyword={keyword} />
                    </div>
                    <div className="news-item-meta">
                      {item.dimensions.slice(0, 1).map((d) => (
                        <span key={d} className="meta-tag dim">{d}</span>
                      ))}
                      <span className="meta-tag">{item.region}</span>
                      <span className="meta-tag">{item.sourceName}</span>
                      <span>{item.publishDate}</span>
                    </div>
                  </div>
                </div>
              </div>
            ))}
          </div>

          {/* 右：详情面板（摘要 / AI 分析 / 原文链接） */}
          <div className="news-detail-pane">
            {!detail ? (
              <Empty description="选择左侧资讯查看详情" />
            ) : (
              <>
                <div className="news-detail-head">
                  <h2>{detail.title}</h2>
                  <div className="news-detail-tags">
                    {detail.dimensions.map((d) => (
                      <span key={d} className="meta-tag dim">{d}</span>
                    ))}
                    <span className="meta-tag">{detail.region}</span>
                    <span className="ai-tag">
                      <RobotOutlined /> AI 生成
                    </span>
                  </div>
                  <div className="news-detail-meta">
                    来源：{detail.sourceName} · 发布时间：{detail.publishDate} ·
                    AI 重要性评分：{detail.analysis.importanceScore} 分
                  </div>
                </div>

                {/* 详情内容：纵向三卡片（摘要 / AI分析 / 原文链接，设计稿 v2） */}
                <div className="news-detail-blocks">
                  <section className="news-block nb-summary">
                    <div className="news-block-head">
                      <span className="nb-icon nb-icon-blue">
                        <FileTextOutlined />
                      </span>
                      <h4>摘要</h4>
                    </div>
                    <p className="nb-text">{detail.summary}</p>
                  </section>

                  <section className="news-block nb-ai">
                    <div className="news-block-head">
                      <span className="nb-icon nb-spark">✦</span>
                      <h4>AI分析</h4>
                    </div>
                    <div className="nb-item">
                      <span className="nb-dot" />
                      <div className="nb-item-body">
                        <span className="nb-label">核心要点：</span>
                        {detail.analysis.coreViews.map((v) => (
                          <div className="nb-text" key={v}>
                            {v}
                          </div>
                        ))}
                      </div>
                    </div>
                    <div className="nb-item">
                      <span className="nb-dot" />
                      <div className="nb-item-body">
                        <span className="nb-label">影响评估：</span>
                        <span className="nb-text">{detail.analysis.impact}</span>
                      </div>
                    </div>
                    <div className="nb-item">
                      <span className="nb-dot" />
                      <div className="nb-item-body">
                        <span className="nb-label">相关机会：</span>
                        <span className="nb-text">{detail.analysis.opportunity}</span>
                      </div>
                    </div>
                  </section>

                  <section className="news-block nb-link">
                    <div className="news-block-head">
                      <span className="nb-icon nb-icon-blue">
                        <LinkOutlined />
                      </span>
                      <h4>原文链接</h4>
                    </div>
                    <a className="nb-link" href={detail.originalUrl} target="_blank" rel="noopener">
                      {detail.title}
                      <ExportOutlined />
                    </a>
                  </section>
                </div>
              </>
            )}
          </div>
        </div>
      )}
    </>
  );
}
