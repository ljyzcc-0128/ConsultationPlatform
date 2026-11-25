import { useEffect, useReducer, useState, type ReactNode } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { Button, DatePicker, Spin } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import {
  ArrowRightOutlined,
  AuditOutlined,
  LineChartOutlined,
  RobotOutlined,
  RocketOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import { EmptyState } from '../../components/EmptyState';
import { DIMENSION_KEY_TO_LABEL } from '../../constants/analysis';
import { getErrorMessage } from '../../api/client';
import { fetchLatestDataDate } from '../../api/news';
import { DIMENSION_CONTENT } from './analysisData';
import {
  fetchDimensionBrief,
  fetchInsights,
  type DimensionBrief,
  type InsightListItem,
} from '../../api/insight';
import { DIMENSION_CATEGORIES, importanceMeta } from '../../constants/insight';

/**
 * 分析中心（v2.0 解析文档第五章口径）：
 * - 首页：四维度概览卡片（数据源=事件情报统计）
 * - 维度子页：每日分析（AI 按本维度当日事件分析其传递信号，非事件总结）+ 当日统计 + 事件情报卡片
 * 全部内容基于 cp_industry_insight（AI 实质性分析链路），无旧维度接口数据。
 * 日期筛选：首页与四个维度 Tab 统一共用同一筛选日期（切 Tab 不丢失），默认展示最新数据日
 * （采集资讯发布时间通常为前一天），DatePicker 可切换任意日期，清空=全部日期，并同步到 URL ?date=。
 */

/** 维度子页 key（导航在侧边栏，路由 /analysis/:tab 驱动） */
const TAB_KEYS = ['policy', 'market', 'industry', 'project'] as const;

const KPI_ICONS = {
  policy: { icon: <AuditOutlined />, bg: '#e8f0ff', color: '#2f6bff' },
  market: { icon: <LineChartOutlined />, bg: '#e8f3ee', color: '#16a34a' },
  industry: { icon: <TeamOutlined />, bg: '#fff4e5', color: '#d97706' },
  project: { icon: <RocketOutlined />, bg: '#f0eaff', color: '#7c5cd6' },
} as const;

const HERO_IMG =
  'https://trae-api-cn.mchost.guru/api/ide/v1/text_to_image?prompt=' +
  encodeURIComponent(
    'large scale solar photovoltaic farm with white battery energy storage containers at golden hour, wide landscape, photorealistic, clean energy future',
  ) +
  '&image_size=landscape_16_9';

/** AI 生成标签（绿色） */
function AiTag() {
  return (
    <span className="ai-tag">
      <RobotOutlined /> AI 生成
    </span>
  );
}

function PageSpin() {
  return (
    <div style={{ display: 'flex', justifyContent: 'center', padding: 96 }}>
      <Spin size="large" />
    </div>
  );
}

/**
 * 分析中心统一日期筛选：首页与四个维度 Tab 共用同一筛选日期，切换 Tab 不丢失。
 * 首次进入以当前路由 ?date= 初始化（刷新/分享可复现）；
 * URL 未带日期时默认取"最新数据日"（采集资讯发布时间通常为前一天，按客户端当天筛选恒为空），
 * 解析期间 date=undefined，子组件跳过查询；null=已清空（全部日期）；
 * 此后以内存共享值为准，并同步回当前路由 URL。
 */
let sharedDate: string | null | undefined = undefined;
/** 本会话最新数据日缓存（DateFilter「回到最新」与空态提示用） */
let latestDataDateCache: string | null = null;

type SetParams = (
  update: URLSearchParams | ((prev: URLSearchParams) => URLSearchParams),
  opts?: { replace?: boolean },
) => void;

function writeDateParam(setSearchParams: SetParams, date: string | null) {
  setSearchParams(
    (prev) => {
      const next = new URLSearchParams(prev);
      if (date) next.set('date', date);
      else next.delete('date');
      return next;
    },
    { replace: true },
  );
}

function useDateParam(): { date: string | null | undefined; setDate: (d: Dayjs | null) => void } {
  const [searchParams, setSearchParams] = useSearchParams();
  const [, forceUpdate] = useReducer((x: number) => x + 1, 0);
  const urlDate = searchParams.get('date');
  if (sharedDate === undefined && urlDate !== null) {
    sharedDate = urlDate; // URL 指定日期 → 立即确定
  }
  const date = sharedDate;
  const setDate = (d: Dayjs | null) => {
    sharedDate = d ? d.format('YYYY-MM-DD') : null;
    writeDateParam(setSearchParams, sharedDate);
  };
  // 首次且 URL 未带日期：解析最新数据日作为默认（接口失败回退客户端今天）
  useEffect(() => {
    if (sharedDate !== undefined) return;
    let cancelled = false;
    fetchLatestDataDate()
      .then((d) => {
        if (cancelled) return;
        latestDataDateCache = d;
        sharedDate = d ?? dayjs().format('YYYY-MM-DD');
        forceUpdate();
      })
      .catch(() => {
        if (cancelled) return;
        sharedDate = dayjs().format('YYYY-MM-DD');
        forceUpdate();
      });
    return () => {
      cancelled = true;
    };
  }, [forceUpdate]);
  // 解析完成后，把统一日期同步回当前 URL（切换维度 Tab / 直接访问无 date 参数路由时）
  useEffect(() => {
    if (date === undefined) return;
    if ((urlDate ?? null) !== date) {
      writeDateParam(setSearchParams, date);
    }
  }, [urlDate, date, setSearchParams]);
  return { date, setDate };
}

function DateFilter({
  date,
  onChange,
}: {
  date: string | null | undefined;
  onChange: (d: Dayjs | null) => void;
}) {
  const showBack = latestDataDateCache != null && date !== undefined && date !== latestDataDateCache;
  return (
    <span style={{ display: 'inline-flex', gap: 8, alignItems: 'center' }}>
      {showBack && (
        <Button size="small" onClick={() => onChange(dayjs(latestDataDateCache!))}>
          回到最新
        </Button>
      )}
      <DatePicker
        allowClear
        placeholder="全部日期"
        value={date ? dayjs(date) : null}
        onChange={onChange}
      />
    </span>
  );
}

export function AnalysisPage() {
  const { tab } = useParams();
  const dimKey = TAB_KEYS.find((k) => k === tab);
  return dimKey ? <DimensionTab dimKey={dimKey} /> : <HomeTab />;
}

/* ---------------- 首页：hero + 四大分析维度概览（事件情报统计） ---------------- */

function HomeTab() {
  const navigate = useNavigate();
  const { date, setDate } = useDateParam();
  const [items, setItems] = useState<InsightListItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    if (date === undefined) {
      // 统一日期解析中（默认取最新数据日）：不请求，保持 loading 占位
      return () => {
        cancelled = true;
      };
    }
    // 默认仅最新数据日事件情报（可切换日期，清空=全部），前端按维度聚合统计
    fetchInsights({ page: 1, size: 100, date: date || undefined })
      .then((d) => { if (!cancelled) setItems(d.items); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); });
    return () => { cancelled = true; };
  }, [date]);

  if (error) return <EmptyState title="分析数据加载失败" description={error} />;
  if (items === null) return <PageSpin />;
  if (items.length === 0) {
    return (
      <EmptyState
        title={date ? '当日暂无分析数据' : '暂无分析数据'}
        description={
          latestDataDateCache != null && date && date !== latestDataDateCache
            ? `该日期暂无数据（当前最新数据日为 ${latestDataDateCache}），可在日期筛选中切回最新。每日信源抓取与 AI 实质性分析完成后，这里会展示四维度事件情报概览。`
            : '每日信源抓取与 AI 实质性分析完成后，这里会展示四维度事件情报概览。'
        }
      />
    );
  }

  const p1Total = items.filter((i) => i.importance === 'P1').length;

  return (
    <>
      {/* hero 横幅 */}
      <div className="analysis-hero">
        <img src={HERO_IMG} alt="全球储能市场分析" />
        <div className="analysis-hero-mask" />
        <div className="analysis-hero-body">
          <h2>四大分析维度概览</h2>
          <p>
            基于全球信源持续采集的市场情报，AI 按事件归并进行实质性分析，
            在政策与合规、市场规模与趋势、行业与竞品、项目与机会四个维度展示。
            当前{date ? '当日' : '累计'}事件情报 {items.length} 条，其中 P1 重大情报 {p1Total} 条。
          </p>
          <Button className="hero-enter-btn" size="large" onClick={() => navigate('/analysis/policy')}>
            进入政策与合规 <ArrowRightOutlined />
          </Button>
        </div>
      </div>

      {/* 日期筛选：默认当日，清空=全部日期 */}
      <div className="dim-date-bar" style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 12 }}>
        <DateFilter date={date} onChange={setDate} />
      </div>

      {/* 2x2 维度概览卡片（本维度事件情报统计，点击进入维度子页） */}
      <div className="dimension-overview" data-testid="dimension-overview">
        {TAB_KEYS.map((key) => {
          const label = DIMENSION_KEY_TO_LABEL[key];
          const content = DIMENSION_CONTENT.find((d) => d.key === key);
          if (!content) return null;
          const categories = DIMENSION_CATEGORIES[key] ?? [];
          const dimItems = items.filter((i) => categories.includes((i.category ?? '').trim()));
          const dimP1 = dimItems.filter((i) => i.importance === 'P1').length;
          const dimP2 = dimItems.filter((i) => i.importance === 'P2').length;
          const conf = KPI_ICONS[key];

          return (
            <div key={key} className="dimension-card" data-testid={`dimension-card-${key}`}>
              <div className="dimension-card-head">
                <span className="dimension-card-icon" style={{ background: conf.bg, color: conf.color }}>
                  {conf.icon}
                </span>
                <button
                  type="button"
                  className="dimension-card-title"
                  onClick={() => navigate(`/analysis/${key}`)}
                >
                  {label}
                </button>
                <span className="dimension-card-count" style={{ color: conf.color }}>
                  {dimItems.length}<small> 条事件</small>
                </span>
                <AiTag />
              </div>
              <p className="dimension-card-desc">{content.description}</p>
              <div className="dim-brief-stats" data-testid={`dimension-stats-${key}`}>
                <span>事件 <b>{dimItems.length}</b></span>
                <span className="is-p1">P1 <b>{dimP1}</b></span>
                <span>P2 <b>{dimP2}</b></span>
              </div>
              <Button block onClick={() => navigate(`/analysis/${key}`)}>
                查看维度详情 <ArrowRightOutlined />
              </Button>
            </div>
          );
        })}
      </div>
    </>
  );
}

/* ---------------- 维度子页：每日分析 Brief + 事件情报（v2.0 文档 5.2） ---------------- */

/** 行内加粗（**text**），其余按纯文本渲染（React 转义，无 XSS） */
function renderInline(text: string, keyPrefix: string) {
  return text.split(/(\*\*[^*]+\*\*)/g).filter(Boolean).map((part, idx) =>
    part.startsWith('**') && part.endsWith('**')
      ? <strong key={`${keyPrefix}-b${idx}`}>{part.slice(2, -2)}</strong>
      : part,
  );
}

/** 每日分析正文为 Markdown（标题/列表/加粗），此处轻量渲染，不引入额外依赖 */
function BriefMarkdown({ text }: { text: string }) {
  const blocks: ReactNode[] = [];
  let list: string[] = [];
  const flushList = () => {
    if (list.length === 0) return;
    const items = list;
    blocks.push(
      <ul key={`ul-${blocks.length}`}>
        {items.map((item, idx) => <li key={idx}>{renderInline(item, `li-${blocks.length}-${idx}`)}</li>)}
      </ul>,
    );
    list = [];
  };
  text.replace(/\r\n/g, '\n').split('\n').forEach((raw) => {
    const line = raw.trim();
    if (!line) { flushList(); return; }
    const heading = /^#{2,4}\s+(.*)$/.exec(line);
    if (heading) {
      flushList();
      blocks.push(<h4 key={`h-${blocks.length}`}>{renderInline(heading[1], `h-${blocks.length}`)}</h4>);
      return;
    }
    const bullet = /^(?:[-*]|\d+\.)\s+(.*)$/.exec(line);
    if (bullet) { list.push(bullet[1]); return; }
    flushList();
    blocks.push(<p key={`p-${blocks.length}`}>{renderInline(line, `p-${blocks.length}`)}</p>);
  });
  flushList();
  return <div className="insight-summary-text dim-brief-md">{blocks}</div>;
}

function DimensionTab({ dimKey }: { dimKey: string }) {
  const label = DIMENSION_KEY_TO_LABEL[dimKey];
  const { date, setDate } = useDateParam();
  const [brief, setBrief] = useState<DimensionBrief | null>(null);
  const [briefError, setBriefError] = useState(false);

  useEffect(() => {
    let cancelled = false;
    setBrief(null);
    setBriefError(false);
    if (date === undefined) {
      // 统一日期解析中：不请求，保持"分析加载中"占位
      return () => {
        cancelled = true;
      };
    }
    fetchDimensionBrief(dimKey, date || undefined)
      .then((b) => { if (!cancelled) setBrief(b); })
      .catch(() => { if (!cancelled) setBriefError(true); });
    return () => { cancelled = true; };
  }, [dimKey, date]);

  return (
    <>
      <div className="dim-head">
        <h2>{label}</h2>
        {/* 日期筛选：默认当日，清空=全部日期（与资讯中心口径一致） */}
        <span style={{ marginLeft: 'auto' }}>
          <DateFilter date={date} onChange={setDate} />
        </span>
      </div>

      {/* 每日分析（AI 按本维度当日事件分析其传递信号，非事件总结） */}
      <div className="dim-section" data-testid={`dimension-brief-${dimKey}`}>
        <h3 className="dim-brief-head">每日分析</h3>
        {brief ? (
          <BriefMarkdown text={brief.content} />
        ) : (
          <p className="insight-summary-text">
            {briefError
              ? `${date ? '本维度当日' : '本维度'}分析尚未生成（每日情报批次后自动生成），可先浏览下方事件情报。`
              : '分析加载中…'}
          </p>
        )}
      </div>

      {/* 事件情报（AI 实质性分析，按本维度归类的事件级 Insight） */}
      <DimensionInsights dimKey={dimKey} date={date} />
    </>
  );
}

/* ---------------- 维度事件情报（AI 实质性分析，v2.0 文档 5.2 四维度归类） ---------------- */

/** 维度子页内嵌的事件情报区：取该维度分类下指定日期的 Insight，P1 优先，点击进 A–I 详情 */
function DimensionInsights({ dimKey, date }: { dimKey: string; date: string | null | undefined }) {
  const navigate = useNavigate();
  const [items, setItems] = useState<InsightListItem[] | null>(null);

  useEffect(() => {
    let cancelled = false;
    if (date === undefined) {
      // 统一日期解析中：不请求
      return () => {
        cancelled = true;
      };
    }
    // 默认仅最新数据日事件情报（可切换日期，清空=全部），前端按维度分类过滤，避免多分类多次请求
    fetchInsights({ page: 1, size: 100, date: date || undefined })
      .then((d) => { if (!cancelled) setItems(d.items); })
      .catch(() => { if (!cancelled) setItems([]); });
    return () => { cancelled = true; };
  }, [date]);

  if (items === null) return null;
  const categories = DIMENSION_CATEGORIES[dimKey] ?? [];
  const matched = items
    .filter((i) => categories.includes((i.category ?? '').trim()))
    .sort((a, b) => (a.importance ?? 'P9').localeCompare(b.importance ?? 'P9'));
  if (matched.length === 0) {
    return (
      <div className="dim-section">
        <h3 className="dim-brief-head">事件情报</h3>
        <p className="insight-summary-text">
          {date ? '本维度当日暂无事件情报；' : '本维度暂无事件情报；'}
          每日信源抓取与 AI 分析完成后自动更新。
        </p>
      </div>
    );
  }

  return (
    <div className="dim-section" data-testid={`dimension-insights-${dimKey}`}>
      <h3 className="dim-brief-head">
        事件情报 · {matched.length} 条
        <span className="dim-brief-date">AI 实质性分析</span>
      </h3>
      <div className="insight-card-list">
        {matched.map((item) => {
          const imp = importanceMeta(item.importance);
          return (
            <button
              key={item.insightId}
              type="button"
              className="insight-card"
              onClick={() => navigate(`/analysis/insights/${item.insightId}`)}
            >
              <span className="insight-card-head">
                <span className="insight-badge" style={{ background: `${imp.color}1a`, color: imp.color }}>
                  {item.importance ?? 'P-'}
                </span>
                <span className="insight-card-cat">{item.category ?? '未分类'}</span>
                <span className="insight-card-flex" />
                {item.region && <span>{item.region}</span>}
                <span className="insight-card-date">{item.eventDate ?? item.analysisAsOf?.slice(0, 10) ?? '-'}</span>
              </span>
              <span className="insight-card-title">{item.title}</span>
              {item.summary && <p className="insight-card-summary">{item.summary}</p>}
            </button>
          );
        })}
      </div>
    </div>
  );
}
