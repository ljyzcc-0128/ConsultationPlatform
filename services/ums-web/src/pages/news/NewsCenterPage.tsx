import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { Button, DatePicker, Drawer, Empty, Spin } from 'antd';
import dayjs from 'dayjs';
import {
  ExportOutlined,
  FileTextOutlined,
  LinkOutlined,
  RobotOutlined,
} from '@ant-design/icons';
import {
  DIMENSION_LABELS,
  REGION_LABELS,
} from '../../constants/analysis';
import {
  fetchDailyBrief,
  type DailyBriefData,
  type DailyBriefItem,
} from '../../api/analysisHome';
import {
  fetchLatestDataDate,
  fetchNews,
  fetchNewsDetail,
  type NewsDetail,
  type NewsItem,
} from '../../api/news';
import { getErrorMessage } from '../../api/client';
import { EmptyState } from '../../components/EmptyState';
import { HighlightText } from '../../components/HighlightText';

const REGION_OPTIONS = ['全部', ...REGION_LABELS] as const;
const DIMENSION_OPTIONS = ['全部', ...DIMENSION_LABELS] as const;

/**
 * AI 重要度评级（对齐咨询中心设计稿 P1/P2/P3 徽标）：
 * 由 AI 重要性评分映射——≥80 P1 头条级 / ≥60 P2 重点 / 其余 P3 常规；未评分不显示。
 */
const impLevel = (score: number | null): 'P1' | 'P2' | 'P3' | null =>
  score == null ? null : score >= 80 ? 'P1' : score >= 60 ? 'P2' : 'P3';
/** 评级排序权重（同级保持服务端时间序） */
const IMP_ORDER: Record<string, number> = { P1: 0, P2: 1, P3: 2 };

const PAGE_SIZE = 20;
/** 侧栏「AI 快讯 / 热门专题」数据源条数（近期资讯，一次拉取派生两个模块） */
const FLASH_FETCH_LIMIT = 30;

/** 每周深度报告栏目占位（版式对齐设计稿三卡；内容由 AI 初稿 + 分析师签发，待接入） */
const REPORT_PLACEHOLDERS = [
  {
    cat: 'POLICY · 政策',
    no: 'W52',
    t: '2026 全球储能政策与关税年报',
    d: '三大市场门槛重构与应对路线图，附各国政策清单。',
    cls: 'nf-rp-policy',
  },
  {
    cat: 'PRICE · 价格',
    no: 'W51',
    t: '储能系统价格拐点研究',
    d: '碳酸锂—电芯—系统价格传导复盘与投标报价锚点建议。',
    cls: 'nf-rp-price',
  },
  {
    cat: 'MARKET · 市场',
    no: 'W50',
    t: '中东大储机会地图',
    d: '沙特/阿联酋/埃及框架采购全解析与竞资格局。',
    cls: 'nf-rp-market',
  },
];

/**
 * 资讯中心（布局对齐咨询中心设计稿 briefing-center-design.html，页面背景沿用平台配色）：
 * 01 今日简报（AI 综述头条：kicker 标签 + 综述 + 要点 + 签发脚注）→
 * 02 简报文章（左列表内部滚动：徽标行/标题/摘要/数据 chips/溯源脚注；右侧栏：我的订阅 / AI 快讯 / 热门专题；点击文章打开阅读抽屉）→
 * 03 每周深度报告（三张栏目封面卡，内容待接入）。
 * 关键词/区域/维度走后端 /api/v1/contents 服务端筛选 + 游标分页；
 * 外部直达 /news/:contentId（如分析中心"查看来源资讯原文"）保持原详情页行为。
 */
export function NewsCenterPage() {
  const { contentId } = useParams();
  const isDirect = Boolean(contentId);
  const [searchParams, setSearchParams] = useSearchParams();
  const keyword = searchParams.get('q') ?? '';
  const region = searchParams.get('region') ?? '全部';
  const dimension = searchParams.get('dim') ?? '全部';
  // 发布日期筛选：URL 参数优先；未指定时默认"最新数据日"（采集资讯发布时间通常为前一天，
  // 按客户端当天筛选恒为空）。解析完成前不拉列表，避免先按错误日期请求一次。
  const urlDate = searchParams.get('date');
  const [defaultDate, setDefaultDate] = useState<string | null>(null);
  const dateResolved = urlDate !== null || defaultDate !== null;
  const date = urlDate ?? defaultDate;

  // 进页面解析一次最新数据日：URL 未带日期时作为默认；带日期时用于空态提示与「回到最新」
  useEffect(() => {
    let cancelled = false;
    fetchLatestDataDate()
      .then((d) => {
        if (!cancelled) setDefaultDate(d ?? dayjs().format('YYYY-MM-DD'));
      })
      .catch(() => {
        if (!cancelled) setDefaultDate(dayjs().format('YYYY-MM-DD'));
      });
    return () => {
      cancelled = true;
    };
  }, []);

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
    if (!dateResolved) {
      // 默认日期解析中：保持 loading，避免按客户端当天先发一次错误请求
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

  // 列表渲染按 AI 重要度排序（P1→P2→P3→未评分，同级保持时间倒序）
  const sortedItems = useMemo(() => {
    return items
      .map((it) => ({ it, lv: impLevel(it.importanceScore) }))
      .sort((a, b) => (IMP_ORDER[a.lv ?? ''] ?? 3) - (IMP_ORDER[b.lv ?? ''] ?? 3))
      .map((x) => x.it);
  }, [items]);

  // 01 今日简报：产业态势研判（最新统计日），hero 展示首个成功维度的综述
  const [brief, setBrief] = useState<DailyBriefData | null>(null);
  useEffect(() => {
    if (isDirect) return;
    let cancelled = false;
    fetchDailyBrief()
      .then((d) => {
        if (!cancelled) setBrief(d);
      })
      .catch(() => {
        if (!cancelled) setBrief(null);
      });
    return () => {
      cancelled = true;
    };
  }, [isDirect]);
  const briefHero: DailyBriefItem | null =
    brief?.briefs.find((b) => b.status === 'SUCCESS') ?? brief?.briefs[0] ?? null;

  // 今日简报「阅读全文」抽屉（对齐设计稿：标签行 / 摘要正文 / AI 研判 / 建议动作）：
  // AI 数据操作 = 维度切换，在当日全维度研判间切换展示（默认选中头版维度）
  const [briefOpen, setBriefOpen] = useState(false);
  const [briefDim, setBriefDim] = useState<string | null>(null);
  const briefActive: DailyBriefItem | null = useMemo(() => {
    if (!brief) return null;
    return (
      brief.briefs.find((b) => b.dimension === (briefDim ?? briefHero?.dimension)) ??
      briefHero ??
      null
    );
  }, [brief, briefDim, briefHero]);

  // 侧栏数据源：近期资讯一次拉取，派生「AI 快讯」（最新 5 条）与「热门专题」（维度计数）
  const [recentItems, setRecentItems] = useState<NewsItem[]>([]);
  useEffect(() => {
    if (isDirect) return;
    let cancelled = false;
    fetchNews({ limit: FLASH_FETCH_LIMIT })
      .then((p) => {
        if (!cancelled) setRecentItems(p.items);
      })
      .catch(() => {
        if (!cancelled) setRecentItems([]);
      });
    return () => {
      cancelled = true;
    };
  }, [isDirect]);
  const flashItems = useMemo(() => recentItems.slice(0, 5), [recentItems]);
  const topics = useMemo(() => {
    const map = new Map<string, number>();
    for (const it of recentItems) {
      // 专题键优先维度，缺维度回退区域/信源（最新一批中标公告类资讯常无维度标注）
      const key = it.dimension || it.region || it.sourceName;
      if (key) map.set(key, (map.get(key) ?? 0) + 1);
    }
    return [...map.entries()].sort((a, b) => b[1] - a[1]).slice(0, 5);
  }, [recentItems]);

  // 阅读抽屉：点击文章/快讯打开，从详情接口拉正文与 AI 分析
  const [drawerId, setDrawerId] = useState<string | null>(null);
  const [drawerDetail, setDrawerDetail] = useState<NewsDetail | null>(null);
  const [drawerLoading, setDrawerLoading] = useState(false);
  useEffect(() => {
    if (!drawerId) {
      setDrawerDetail(null);
      return;
    }
    let cancelled = false;
    setDrawerLoading(true);
    setDrawerDetail(null);
    fetchNewsDetail(drawerId)
      .then((d) => {
        if (!cancelled) setDrawerDetail(d);
      })
      .catch(() => {
        if (!cancelled) setDrawerDetail(null);
      })
      .finally(() => {
        if (!cancelled) setDrawerLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [drawerId]);

  // 直达模式（/news/:contentId）：只拉 URL 指定那条的详情，展示完整详情页（含原文正文）
  const [directDetail, setDirectDetail] = useState<NewsDetail | null>(null);
  const [directLoading, setDirectLoading] = useState(false);
  useEffect(() => {
    if (!isDirect || !contentId) return;
    let cancelled = false;
    setDirectLoading(true);
    setDirectDetail(null);
    fetchNewsDetail(contentId)
      .then((d) => {
        if (!cancelled) setDirectDetail(d);
      })
      .catch(() => {
        if (!cancelled) setDirectDetail(null);
      })
      .finally(() => {
        if (!cancelled) setDirectLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [isDirect, contentId]);

  // 我的订阅（界面交互对齐设计稿：勾选/频率切换；保存待接入管理后台-推送管理）
  const [subs, setSubs] = useState<{ regions: string[]; dims: string[]; freq: string }>({
    regions: ['全球', '欧洲'],
    dims: ['政策与合规', '项目与机会'],
    freq: '每日',
  });
  const toggleSub = (kind: 'regions' | 'dims', v: string) =>
    setSubs((p) => ({
      ...p,
      [kind]: p[kind].includes(v) ? p[kind].filter((x) => x !== v) : [...p[kind], v],
    }));

  // 外部直达（如分析中心"查看来源资讯原文"）：只展示 URL 指定的那条资讯详情，不带列表/筛选
  if (isDirect) {
    const directNode = directLoading ? (
      <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
        <Spin />
      </div>
    ) : !directDetail ? (
      <div className="news-404">
        <div className="news-404-code">404</div>
        <div className="news-404-title">资讯不存在或已下架</div>
        <div className="news-404-desc">该资讯可能已被移除，或链接标识有误。可返回资讯中心浏览最新内容。</div>
        <Link to="/news">
          <Button type="primary">返回资讯中心</Button>
        </Link>
      </div>
    ) : (
      <NewsDetailView view={directDetail} keyword={keyword} showBody />
    );
    return (
      <>
        <Link to="/news" className="news-back-link">
          ← 返回资讯列表
        </Link>
        <div className="news-detail-pane">{directNode}</div>
      </>
    );
  }

  /** 热门专题点击：专题键为维度/区域时联动筛选，信源名不联动 */
  const topicClick = (name: string) => {
    if ((DIMENSION_LABELS as readonly string[]).includes(name)) updateParam('dim', name);
    else if ((REGION_LABELS as readonly string[]).includes(name)) updateParam('region', name);
  };

  /** 文章卡（对齐设计稿 .article）：徽标行 / 标题 / 摘要 / 数据 chips / 溯源脚注 */
  const renderArticleCard = (item: NewsItem) => {
    const lv = impLevel(item.importanceScore);
    return (
      <div
        key={item.articleId}
        className="nf-article"
        role="button"
        tabIndex={0}
        onClick={() => setDrawerId(item.articleId)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            setDrawerId(item.articleId);
          }
        }}
      >
        <div className="nf-art-top">
          {lv && (
            <span
              className={`news-imp ${lv.toLowerCase()}`}
              title="AI 重要度评级：P1 头条级 / P2 重点 / P3 常规"
            >
              {lv}
            </span>
          )}
          {item.dimension && <span className="meta-tag dim">{item.dimension}</span>}
          {item.region && <span className="meta-tag">{item.region}</span>}
          {lv === 'P1' && <span className="nf-art-hot">头条</span>}
          <span className="news-item-ai">
            <RobotOutlined /> AI 分析
          </span>
          <span className="nf-art-time">{item.publishDate ?? ''}</span>
        </div>
        <h4 className="nf-art-title">
          <HighlightText text={item.title} keyword={keyword} />
        </h4>
        {item.summary && (
          <p className="nf-art-sum">
            <HighlightText text={item.summary} keyword={keyword} />
          </p>
        )}
        {item.category && item.category.length > 0 && (
          <div className="nf-art-chips">
            {item.category.slice(0, 3).map((c) => (
              <span key={c} className="nf-chip">
                {c}
              </span>
            ))}
          </div>
        )}
        <div className="nf-art-foot">
          <span>来源 {item.sourceName ?? '综合信源'} · 已溯源</span>
          <span className="nf-art-read">阅读全文 →</span>
        </div>
      </div>
    );
  };

  /** 要点行：keyInsights / judgment，"前缀："自动加粗（对齐设计稿 .points） */
  const renderPoint = (text: string, i: number) => {
    const idx = text.indexOf('：');
    return (
      <div className="nf-point" key={i}>
        <i />
        <span>
          {idx > 0 && idx <= 10 ? (
            <>
              <b>{text.slice(0, idx + 1)}</b>
              {text.slice(idx + 1)}
            </>
          ) : (
            text
          )}
        </span>
      </div>
    );
  };

  return (
    <>
      {/* 日期筛选（设计稿未含，保留既有检索能力） */}
      <div className="news-toolbar">
        {defaultDate && date !== defaultDate && (
          <Button size="large" onClick={() => updateParam('date', defaultDate)} data-testid="news-back-to-latest">
            回到最新
          </Button>
        )}
        <DatePicker
          size="large"
          value={date ? dayjs(date) : null}
          onChange={(d) => updateParam('date', d ? d.format('YYYY-MM-DD') : null)}
          placeholder="选择日期"
          data-testid="news-date-picker"
        />
      </div>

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

      {/* 01 今日简报：AI 综述头条（取自产业态势研判最新统计日） */}
      <div className="nf-sec-head">
        <span className="nf-sec-no">01</span>
        <h2>今日简报</h2>
        <span className="nf-sec-en">DAILY BRIEF</span>
        <span className="nf-sec-note">按当前筛选自动生成：区域 × 维度的头条综述（AI 分析）</span>
      </div>
      {briefHero && briefHero.status === 'SUCCESS' ? (
        <div className="nf-hero" data-testid="daily-brief-hero">
          <div className="nf-hero-tags">
            <span className="meta-tag">{region === '全部' ? '全球' : region}</span>
            <span className="meta-tag dim">{dimension === '全部' ? '综合版' : dimension}</span>
            <span className="news-item-ai">
              <RobotOutlined /> AI 分析
            </span>
            <span className="nf-hero-issue">
              第 {brief?.availableDates.length ?? 1} 期 · {brief?.statDate}
            </span>
          </div>
          <h3 className="nf-hero-title">{briefHero.dimension}维度 · 今日产业态势综述</h3>
          <p className="nf-hero-summary">{briefHero.summary}</p>
          {/* 要点：态势判断结论 + 关键洞察（"前缀："加粗，圆点标记对齐设计稿） */}
          <div className="nf-hero-points">
            {briefHero.judgment && renderPoint(`态势判断：${briefHero.judgment}`, -1)}
            {(briefHero.keyInsights ?? []).map((k, i) => renderPoint(k, i))}
          </div>
          <div className="nf-hero-foot">
            <span>
              生成：{briefHero.generatedAt?.replace('T', ' ').slice(0, 16) ?? '-'} · 模型：
              {briefHero.aiModel ?? '-'} · 依据资讯 {briefHero.newsCount ?? '-'} 条
            </span>
            <span className="news-item-ai">AI 推断 · 分析师复核后签发</span>
            <button
              type="button"
              className="nf-btn"
              onClick={() => setBriefOpen(true)}
              data-testid="daily-brief-read-more"
            >
              阅读全文 →
            </button>
          </div>
        </div>
      ) : (
        <div className="nf-hero nf-hero-empty">
          <p className="nf-hero-summary">
            今日简报待生成：AI 综述在每日情报批次后自动产出，可稍后刷新，或
            <Link to="/analysis/daily-brief"> 查看历史研判 →</Link>
          </p>
        </div>
      )}

      {/* 02 简报文章：左列表（内部滚动，高度=右栏）+ 右侧栏（我的订阅 / AI 快讯 / 热门专题） */}
      <div className="nf-sec-head">
        <span className="nf-sec-no">02</span>
        <h2>简报文章</h2>
        <span className="nf-sec-en">ARTICLES</span>
        <span className="nf-sec-note">
          当前筛选：{region === '全部' ? '全球' : region} × {dimension === '全部' ? '全部维度' : dimension} · 共{' '}
          {items.length} 篇 · 按 AI 重要度排序
        </span>
      </div>
      <div className="nf-grid">
        {/* 左：文章列表（容器内滚动，其余文章滑动查看） */}
        <div className="nf-listwrap" data-testid="news-list">
          <div className="nf-list">
            {error ? (
              <EmptyState title="资讯加载失败" description={error} />
            ) : loading ? (
              <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
                <Spin />
              </div>
            ) : items.length === 0 ? (
              <EmptyState
                title="没有符合条件的资讯"
                description={
                  defaultDate && date && date !== defaultDate
                    ? `该日期暂无数据（当前最新数据日为 ${defaultDate}），可点击「回到最新」查看。`
                    : '当前搜索 / 筛选条件下没有匹配的资讯，可尝试更换关键词或放宽筛选。'
                }
              />
            ) : (
              <>
                {sortedItems.map(renderArticleCard)}
                {hasMore && (
                  <Button block loading={loadingMore} onClick={loadMore}>
                    加载更多
                  </Button>
                )}
              </>
            )}
          </div>
        </div>

        {/* 右侧栏 */}
        <aside className="nf-side">
          {/* 我的订阅（交互对齐设计稿：区域×维度勾选 + 推送频率；保存由管理后台统一配置） */}
          <div className="nf-card">
            <div className="nf-side-head">
              我的订阅 <span className="nf-side-en">SUBSCRIPTION</span>
            </div>
            <p className="nf-side-text">勾选后每日简报按所选组合生成并推送</p>
            <div className="nf-sub-row">
              {REGION_OPTIONS.filter((r) => r !== '全部').map((r) => (
                <button
                  key={r}
                  type="button"
                  className={subs.regions.includes(r) ? 'on' : ''}
                  onClick={() => toggleSub('regions', r)}
                >
                  {r}
                </button>
              ))}
            </div>
            <div className="nf-sub-row">
              {DIMENSION_OPTIONS.filter((d) => d !== '全部').map((d) => (
                <button
                  key={d}
                  type="button"
                  className={`d2 ${subs.dims.includes(d) ? 'on' : ''}`}
                  onClick={() => toggleSub('dims', d)}
                >
                  {d}
                </button>
              ))}
            </div>
            <div className="nf-freq-row">
              推送频率
              <span className="nf-seg">
                {['每日', '每周', '实时'].map((f) => (
                  <button
                    key={f}
                    type="button"
                    className={subs.freq === f ? 'on' : ''}
                    onClick={() => setSubs((p) => ({ ...p, freq: f }))}
                  >
                    {f}
                  </button>
                ))}
              </span>
              <span className="nf-sub-tip">
                已选 {subs.regions.length}×{subs.dims.length} 组合
              </span>
            </div>
            <p className="nf-side-note">推送组合与频率的保存由管理后台「推送管理」统一配置</p>
          </div>

          {/* AI 快讯（近期资讯最新 5 条，时间金色标记对齐设计稿） */}
          <div className="nf-card">
            <div className="nf-side-head">
              AI 快讯 <span className="nf-side-en">FLASH</span>
              <span className="nf-side-note-tag">分钟级 · <b>AI 推断</b></span>
            </div>
            {flashItems.length === 0 ? (
              <p className="nf-side-text">暂无快讯。</p>
            ) : (
              flashItems.map((it) => (
                <button
                  key={it.articleId}
                  type="button"
                  className="nf-flash-row"
                  onClick={() => setDrawerId(it.articleId)}
                >
                  <span className="nf-flash-time">
                    {(it.publishTime ?? it.publishDate ?? '').replace('T', ' ').slice(5, 16)}
                  </span>
                  <span className="nf-flash-title">
                    <HighlightText text={it.title} keyword={keyword} />
                  </span>
                </button>
              ))
            )}
          </div>

          {/* 热门专题（近期资讯按维度/区域/信源计数 Top5，排名样式对齐设计稿） */}
          <div className="nf-card">
            <div className="nf-side-head">
              热门专题 <span className="nf-side-en">TOPICS</span>
            </div>
            {topics.length === 0 ? (
              <p className="nf-side-text">暂无专题数据。</p>
            ) : (
              topics.map(([name, cnt], i) => (
                <button
                  key={name}
                  type="button"
                  className="nf-topic-row"
                  title={
                    (DIMENSION_LABELS as readonly string[]).includes(name) ||
                    (REGION_LABELS as readonly string[]).includes(name)
                      ? `按「${name}」筛选`
                      : name
                  }
                  onClick={() => topicClick(name)}
                >
                  <span className={`nf-topic-rk ${i === 0 ? 'hot' : ''}`}>{i + 1}</span>
                  <span className="nf-topic-name">{name}</span>
                  <span className="nf-topic-cnt">{cnt} 篇</span>
                </button>
              ))
            )}
          </div>
        </aside>
      </div>

      {/* 03 每周深度报告：三张栏目封面卡（版式对齐设计稿；内容由 AI 初稿 + 分析师签发，待接入） */}
      <div className="nf-sec-head">
        <span className="nf-sec-no">03</span>
        <h2>每周深度报告</h2>
        <span className="nf-sec-en">WEEKLY DEEP DIVE</span>
        <span className="nf-sec-note">AI 生成初稿 + 分析师人工复核签发 · 每周五更新</span>
      </div>
      <div className="nf-report-grid">
        {REPORT_PLACEHOLDERS.map((r) => (
          <div className="nf-report" key={r.no}>
            <div className={`nf-rp-cover ${r.cls}`}>
              <span className="nf-rp-cat">
                {r.cat} · WEEKLY {r.no}
              </span>
              <h4>{r.t}</h4>
            </div>
            <div className="nf-rp-body">
              <p>{r.d}</p>
              <div className="nf-rp-meta">
                <span className="news-item-ai">AI 初稿 + 人工签发</span>
                <button className="nf-rp-btn" disabled title="报告内容待接入">
                  待上线
                </button>
              </div>
            </div>
          </div>
        ))}
      </div>

      {/* 阅读抽屉：文章 / 快讯共用 */}
      <Drawer
        open={!!drawerId}
        onClose={() => setDrawerId(null)}
        width={720}
        title="简报文章 · 阅读全文"
        destroyOnHidden
      >
        {drawerLoading ? (
          <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
            <Spin />
          </div>
        ) : !drawerDetail ? (
          <Empty description="资讯不存在或已下架" />
        ) : (
          <NewsDetailView view={drawerDetail} keyword={keyword} />
        )}
      </Drawer>

      {/* 今日简报「阅读全文」抽屉（对齐设计稿全文结构，内容接 AI 研判真实数据） */}
      <Drawer
        open={briefOpen}
        onClose={() => setBriefOpen(false)}
        width={720}
        title="今日简报 · 阅读全文"
        destroyOnHidden
      >
        {!brief ? (
          <Empty description="今日简报待生成：AI 综述在每日情报批次后自动产出，可稍后刷新。" />
        ) : (
          <>
            {/* AI 数据操作：当日全维度研判切换 */}
            <div className="nf-sub-row" style={{ marginBottom: 12 }}>
              {brief.briefs.map((b) => (
                <button
                  key={b.dimension}
                  type="button"
                  className={`d2 ${briefActive?.dimension === b.dimension ? 'on' : ''}`}
                  onClick={() => setBriefDim(b.dimension)}
                >
                  {b.dimension}
                </button>
              ))}
            </div>
            {briefActive ? (
              <div data-testid="daily-brief-reader">
                {/* ① 标签行：区域 / 维度 / AI 分析 / 期号 */}
                <div className="nf-hero-tags" style={{ marginBottom: 8 }}>
                  <span className="meta-tag">{region === '全部' ? '全球' : region}</span>
                  <span className="meta-tag dim">{briefActive.dimension}维度</span>
                  <span className="news-item-ai">
                    <RobotOutlined /> AI 分析
                  </span>
                  <span className="nf-hero-issue">
                    第 {brief.availableDates.length ?? 1} 期 · {brief.statDate}
                  </span>
                </div>
                {/* 版本头：生成时间 · 模型 · 依据资讯 · 复核签发（溯源） */}
                <div className="nf-rd-meta">
                  生成：{briefActive.generatedAt?.replace('T', ' ').slice(0, 16) ?? '-'} · 模型：
                  {briefActive.aiModel ?? '-'} · 依据资讯 {briefActive.newsCount ?? '-'} 条 ·
                  分析师复核后签发
                </div>
                {briefActive.status === 'SUCCESS' ? (
                  <>
                    <h3 className="nf-rd-title">
                      {briefActive.dimension}维度 · 今日产业态势综述
                    </h3>
                    {/* ② 摘要正文（AI 综述导语，精简版全文） */}
                    <p className="nf-rd-text">{briefActive.summary}</p>
                    {/* ④ AI 研判：态势判断 + 关键洞察 + 重点关注 */}
                    <div className="nf-rd-sec">
                      <div className="nf-rd-sec-t">
                        AI 研判
                        <span className="news-item-ai">
                          <RobotOutlined /> 分析师复核后签发
                        </span>
                      </div>
                      {briefActive.judgment && (
                        <p className="nf-rd-text" style={{ marginBottom: 10 }}>
                          <b style={{ color: '#17233d' }}>态势判断：</b>
                          {briefActive.judgment}
                        </p>
                      )}
                      {(briefActive.keyInsights ?? []).length > 0 && (
                        <>
                          <div className="nf-rd-label">关键洞察</div>
                          <div className="nf-hero-points" style={{ marginBottom: 12 }}>
                            {briefActive.keyInsights!.map((k, i) => renderPoint(k, i))}
                          </div>
                        </>
                      )}
                      {(briefActive.focusItems ?? []).length > 0 && (
                        <>
                          <div className="nf-rd-label">重点关注</div>
                          <div className="nf-hero-points" style={{ marginBottom: 0 }}>
                            {briefActive.focusItems!.map((k, i) => renderPoint(k, i))}
                          </div>
                        </>
                      )}
                    </div>
                    {/* 建议动作 */}
                    {(briefActive.actions ?? []).length > 0 && (
                      <div className="nf-rd-card">
                        <div className="nf-rd-sec-t" style={{ margin: '0 0 6px' }}>建议动作</div>
                        <div className="nf-hero-points" style={{ marginBottom: 0 }}>
                          {briefActive.actions!.map((k, i) => renderPoint(k, i))}
                        </div>
                      </div>
                    )}
                  </>
                ) : (
                  <div className="nf-rd-fail">
                    该维度简报生成失败：{briefActive.errorSummary ?? '未知原因'}
                    ，可稍后刷新或切换其他维度查看。
                  </div>
                )}
                <p style={{ margin: '18px 0 0', fontSize: 12 }}>
                  <Link to="/analysis/daily-brief">查看完整研判页（历史日期回溯）→</Link>
                </p>
              </div>
            ) : (
              <Empty description="暂无简报数据" />
            )}
          </>
        )}
      </Drawer>
    </>
  );
}

/** 详情内容（摘要 / AI 分析 / 原文链接三卡片；阅读抽屉与外部直达共用，直达模式额外展示原文正文） */
function NewsDetailView({
  view,
  keyword,
  showBody = false,
}: {
  view: NewsDetail;
  keyword: string;
  showBody?: boolean;
}) {
  // AI 分析三段取数：优先新字段，旧数据回退映射
  // （policyPoints→政策要点，空则回退 coreViews；industryImpact→行业影响，空则回退 impact；
  //   companySuggestions→企业建议，空则回退 opportunity）
  const policyPoints = view.analysis?.policyPoints || null;
  const policyFallback = view.analysis?.coreViews?.length ? view.analysis.coreViews : null;
  const industryImpact = view.analysis?.industryImpact || view.analysis?.impact || null;
  const companySuggestions =
    view.analysis?.companySuggestions || view.analysis?.opportunity || null;
  const hasPolicySection = !!policyPoints || !!policyFallback;
  return (
    <>
      <div className="news-detail-head">
        <h2>
          <HighlightText text={view.title} keyword={keyword} />
        </h2>
        <div className="news-detail-tags">
          <span className="meta-tag">储能资讯平台</span>
          <span className="meta-tag dim">行业资讯</span>
          {view.dimension && <span className="meta-tag dim">{view.dimension}</span>}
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
              {hasPolicySection && (
                <div className="nb-item">
                  <span className="nb-dot" />
                  <div className="nb-item-body">
                    <span className="nb-label">政策要点：</span>
                    {policyPoints ? (
                      <span className="nb-text">{policyPoints}</span>
                    ) : (
                      policyFallback?.map((v) => (
                        <div className="nb-text" key={v}>
                          {v}
                        </div>
                      ))
                    )}
                  </div>
                </div>
              )}
              {industryImpact && (
                <div className="nb-item">
                  <span className="nb-dot" />
                  <div className="nb-item-body">
                    <span className="nb-label">行业影响：</span>
                    <span className="nb-text">{industryImpact}</span>
                  </div>
                </div>
              )}
              {companySuggestions && (
                <div className="nb-item">
                  <span className="nb-dot" />
                  <div className="nb-item-body">
                    <span className="nb-label">企业建议：</span>
                    <span className="nb-text">{companySuggestions}</span>
                  </div>
                </div>
              )}
              {!hasPolicySection && !industryImpact && !companySuggestions && (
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
