import { useCallback, useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { Button, DatePicker, Empty, Input, Spin } from 'antd';
import dayjs from 'dayjs';
import {
  ExportOutlined,
  FileTextOutlined,
  LinkOutlined,
  RobotOutlined,
  SearchOutlined,
} from '@ant-design/icons';
import {
  DIMENSION_LABELS,
  REGION_LABELS,
} from '../../constants/analysis';
import {
  fetchNews,
  fetchNewsDetail,
  type NewsDetail,
  type NewsItem,
} from '../../api/news';
import { fetchInsightStats, type InsightListItem } from '../../api/insight';
import { importanceMeta } from '../../constants/insight';
import { getErrorMessage } from '../../api/client';
import { EmptyState } from '../../components/EmptyState';
import { HighlightText } from '../../components/HighlightText';

/** 列表缩略图（生成式配图，与资讯主题一致的通用视觉） */
const NEWS_THUMB_URL =
  'https://trae-api-cn.mchost.guru/api/ide/v1/text_to_image?prompt=' +
  encodeURIComponent(
    'solar panels and battery energy storage containers, clean energy industry news concept, blue tone, minimal flat illustration',
  ) +
  '&image_size=square';

const REGION_OPTIONS = ['全部', ...REGION_LABELS] as const;
const DIMENSION_OPTIONS = ['全部', ...DIMENSION_LABELS] as const;

const PAGE_SIZE = 20;

/**
 * 资讯中心（设计稿 v2）：真实采集资讯 + AI 分析（服务端筛选）。
 * 关键词/区域/维度走后端 /api/v1/contents 服务端筛选 + 游标分页加载更多；
 * 详情含正文与 AI 分析（cp_news_analysis），未加工的资讯显示"AI 分析生成中"。
 * 外部直达 /news/:contentId（如分析中心"查看来源资讯原文"）只展示对应资讯详情。
 */
export function NewsCenterPage() {
  const { contentId } = useParams();
  const isDirect = Boolean(contentId);
  const [searchParams, setSearchParams] = useSearchParams();
  const keyword = searchParams.get('q') ?? '';
  const region = searchParams.get('region') ?? '全部';
  const dimension = searchParams.get('dim') ?? '全部';
  // 发布日期筛选：默认当天（列表只展示当日最新数据），可切换其他日期，清空=全部日期
  const date = searchParams.get('date') ?? dayjs().format('YYYY-MM-DD');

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

  // 列表：筛选条件变化时重置并拉第一页
  const [items, setItems] = useState<NewsItem[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    if (isDirect) {
      // 直达模式不拉列表（只展示 URL 指定的那条资讯）
      setLoading(false);
      return () => {
        cancelled = true;
      };
    }
    setLoading(true);
    setError(null);
    fetchNews({
      limit: PAGE_SIZE,
      q: keyword || undefined,
      date: date || undefined,
      region: region !== '全部' ? region : undefined,
      dimension: dimension !== '全部' ? dimension : undefined,
    })
      .then((page) => {
        if (cancelled) return;
        setItems(page.items);
        setCursor(page.nextCursor);
        setHasMore(page.hasMore);
      })
      .catch((e) => {
        if (!cancelled) setError(getErrorMessage(e));
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [keyword, date, region, dimension, isDirect]);

  const loadMore = useCallback(() => {
    if (!cursor || loadingMore) return;
    setLoadingMore(true);
    fetchNews({
      limit: PAGE_SIZE,
      cursor,
      q: keyword || undefined,
      date: date || undefined,
      region: region !== '全部' ? region : undefined,
      dimension: dimension !== '全部' ? dimension : undefined,
    })
      .then((page) => {
        setItems((prev) => [...prev, ...page.items]);
        setCursor(page.nextCursor);
        setHasMore(page.hasMore);
      })
      .catch((e) => setError(getErrorMessage(e)))
      .finally(() => setLoadingMore(false));
  }, [cursor, loadingMore, keyword, date, region, dimension]);

  // 详情：当前选中项（直达模式取 URL contentId，否则默认第一条），从详情接口拉正文与 AI 分析
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const currentId =
    isDirect && contentId
      ? contentId
      : items.some((i) => i.articleId === selectedId)
        ? selectedId
        : (items[0]?.articleId ?? null);
  const selectedItem = items.find((i) => i.articleId === currentId) ?? null;

  const [detail, setDetail] = useState<NewsDetail | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  useEffect(() => {
    if (!currentId) {
      setDetail(null);
      return;
    }
    let cancelled = false;
    setDetailLoading(true);
    setDetail(null);
    fetchNewsDetail(currentId)
      .then((d) => {
        if (!cancelled) setDetail(d);
      })
      .catch(() => {
        if (!cancelled) setDetail(null);
      })
      .finally(() => {
        if (!cancelled) setDetailLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [currentId]);

  // 详情展示优先取完整详情，未加载完成时回退列表项字段（标题/来源等即时可见）
  const view: (NewsItem & {
    analysis?: NewsDetail['analysis'];
    body?: string | null;
  }) | null = detail ?? selectedItem;

  // 事件情报条：AI 实质性分析的最新事件卡片（引流分析中心 /analysis/insights）
  const [latestInsights, setLatestInsights] = useState<InsightListItem[]>([]);
  useEffect(() => {
    let cancelled = false;
    fetchInsightStats()
      .then((s) => { if (!cancelled) setLatestInsights(s.latest.slice(0, 4)); })
      .catch(() => { /* 情报未生成时静默隐藏该条 */ });
    return () => { cancelled = true; };
  }, []);

  // 详情面板内容（master-detail 右栏 / 外部直达整页共用）
  const detailNode =
    detailLoading && !detail ? (
      <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
        <Spin />
      </div>
    ) : !view ? (
      <Empty description={isDirect ? '未找到该资讯' : '选择左侧资讯查看详情'} />
    ) : (
      <NewsDetailView view={view} keyword={keyword} showBody={isDirect} />
    );

  // 外部直达（如分析中心"查看来源资讯原文"）：只展示 URL 指定的那条资讯详情，不带列表/筛选
  if (isDirect) {
    return (
      <>
        <Link to="/news" className="news-back-link">
          ← 返回资讯列表
        </Link>
        <div className="news-detail-pane">{detailNode}</div>
      </>
    );
  }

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
        {/* 日期切换：默认当天最新数据，可更换日期（清空=全部日期） */}
        <DatePicker
          size="large"
          value={date ? dayjs(date) : null}
          onChange={(d) => updateParam('date', d ? d.format('YYYY-MM-DD') : null)}
          placeholder="选择日期"
          data-testid="news-date-picker"
        />
      </div>

      {/* 事件情报条：AI 按事件归并的实质性分析（点击进入分析中心详情） */}
      {latestInsights.length > 0 && (
        <div className="insight-strip" data-testid="insight-strip">
          <div className="insight-strip-head">
            <b>今日事件情报</b>
            <span className="ai-tag"><RobotOutlined /> AI 实质性分析</span>
            <Link to="/analysis/insights" className="insight-strip-more">全部情报 →</Link>
          </div>
          <div className="insight-strip-list">
            {latestInsights.map((item) => {
              const imp = importanceMeta(item.importance);
              return (
                <Link
                  key={item.insightId}
                  to={`/analysis/insights/${item.insightId}`}
                  className="insight-strip-card"
                >
                  <span className="insight-badge" style={{ background: `${imp.color}1a`, color: imp.color }}>
                    {item.importance ?? 'P-'}
                  </span>
                  <span className="insight-strip-title">{item.title}</span>
                  {item.region && <span className="meta-tag">{item.region}</span>}
                </Link>
              );
            })}
          </div>
        </div>
      )}

      {/* 两行 pill 筛选：区域 / 维度（服务端筛选） */}
      <div className="pill-rows">
        <div className="pill-row">
          <span className="pill-row-label">区域</span>
          {REGION_OPTIONS.map((r) => (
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
          {DIMENSION_OPTIONS.map((d) => (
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
      {error ? (
        <EmptyState title="资讯加载失败" description={error} />
      ) : !loading && items.length === 0 ? (
        <EmptyState
          title="没有符合条件的资讯"
          description="当前搜索 / 筛选条件下没有匹配的资讯，可尝试更换关键词或放宽筛选。"
        />
      ) : (
        <div className="news-layout">
          {/* 左：资讯列表（约 40% 宽，游标分页加载更多） */}
          <div className="news-list-pane" data-testid="news-list">
            <div className="ai-tag" style={{ alignSelf: 'flex-start', marginBottom: 2 }}>
              <RobotOutlined /> AI 分析 · 已加载 {items.length} 条
            </div>
            {loading ? (
              <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
                <Spin />
              </div>
            ) : (
              <>
                {items.map((item) => (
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
                          <HighlightText text={item.summary ?? ''} keyword={keyword} />
                        </div>
                        <div className="news-item-meta">
                          {item.dimension && (
                            <span className="meta-tag dim">{item.dimension}</span>
                          )}
                          {item.region && <span className="meta-tag">{item.region}</span>}
                          {item.sourceName && (
                            <span className="meta-tag">{item.sourceName}</span>
                          )}
                          <span>{item.publishDate ?? ''}</span>
                        </div>
                      </div>
                    </div>
                  </div>
                ))}
                {hasMore && (
                  <Button
                    block
                    style={{ marginTop: 8 }}
                    loading={loadingMore}
                    onClick={loadMore}
                  >
                    加载更多
                  </Button>
                )}
              </>
            )}
          </div>

          {/* 右：详情面板（摘要 / AI 分析 / 原文链接） */}
          <div className="news-detail-pane">
            {detailNode}
          </div>
        </div>
      )}
    </>
  );
}

/** 详情面板内容（摘要 / AI 分析 / 原文链接三卡片，master-detail 右栏与外部直达共用；直达模式额外展示原文正文） */
function NewsDetailView({
  view,
  keyword,
  showBody = false,
}: {
  view: (NewsItem & {
    analysis?: NewsDetail['analysis'];
    body?: string | null;
  }) | null;
  keyword: string;
  showBody?: boolean;
}) {
  if (!view) return null;
  return (
    <>
      <div className="news-detail-head">
        <h2>
          <HighlightText text={view.title} keyword={keyword} />
        </h2>
        <div className="news-detail-tags">
          {view.dimension && (
            <span className="meta-tag dim">{view.dimension}</span>
          )}
          {view.region && <span className="meta-tag">{view.region}</span>}
          {view.analysis?.importanceScore != null && (
            <span className="meta-tag">{view.analysis.importanceScore} 分</span>
          )}
          <span className="ai-tag">
            <RobotOutlined /> AI 生成
          </span>
        </div>
        <div className="news-detail-meta">
          来源：{view.sourceName ?? '综合信源'} · 发布时间：
          {view.publishDate ?? '未知'}
          {view.analysis?.importanceScore != null &&
            ` · AI 重要性评分：${view.analysis.importanceScore} 分`}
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
          <p className="nb-text">{view.summary ?? '暂无摘要'}</p>
        </section>

        {showBody && view.body && (
          <section className="news-block nb-summary">
            <div className="news-block-head">
              <span className="nb-icon nb-icon-blue">
                <FileTextOutlined />
              </span>
              <h4>原文正文</h4>
            </div>
            <p className="nb-text" style={{ whiteSpace: 'pre-wrap' }}>{view.body}</p>
          </section>
        )}

        <section className="news-block nb-ai">
          <div className="news-block-head">
            <span className="nb-icon nb-spark">✦</span>
            <h4>AI分析</h4>
          </div>
          {view.analysis ? (
            <>
              {view.analysis.coreViews?.length ? (
                <div className="nb-item">
                  <span className="nb-dot" />
                  <div className="nb-item-body">
                    <span className="nb-label">核心要点：</span>
                    {view.analysis.coreViews.map((v) => (
                      <div className="nb-text" key={v}>
                        {v}
                      </div>
                    ))}
                  </div>
                </div>
              ) : null}
              {view.analysis.impact && (
                <div className="nb-item">
                  <span className="nb-dot" />
                  <div className="nb-item-body">
                    <span className="nb-label">影响评估：</span>
                    <span className="nb-text">{view.analysis.impact}</span>
                  </div>
                </div>
              )}
              {view.analysis.opportunity && (
                <div className="nb-item">
                  <span className="nb-dot" />
                  <div className="nb-item-body">
                    <span className="nb-label">相关机会：</span>
                    <span className="nb-text">{view.analysis.opportunity}</span>
                  </div>
                </div>
              )}
              {!view.analysis.coreViews?.length &&
                !view.analysis.impact &&
                !view.analysis.opportunity && (
                  <p className="nb-text">AI 分析内容生成中，敬请期待。</p>
                )}
            </>
          ) : (
            <p className="nb-text">该资讯尚未完成 AI 分析，稍后刷新即可查看。</p>
          )}
        </section>

        {view.originalUrl && (
          <section className="news-block nb-link">
            <div className="news-block-head">
              <span className="nb-icon nb-icon-blue">
                <LinkOutlined />
              </span>
              <h4>原文链接</h4>
            </div>
            <a className="nb-link" href={view.originalUrl} target="_blank" rel="noopener">
              {view.title}
              <ExportOutlined />
            </a>
          </section>
        )}
      </div>
    </>
  );
}
