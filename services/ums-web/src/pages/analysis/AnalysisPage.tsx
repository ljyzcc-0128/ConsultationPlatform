import { useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { Button, Spin } from 'antd';
import {
  ArrowRightOutlined,
  AuditOutlined,
  LineChartOutlined,
  RobotOutlined,
  RocketOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import { LazyChart } from '../../components/LazyChart';
import { EmptyState } from '../../components/EmptyState';
import { getChartTheme, type ChartPalette } from '../../theme/chartTheme';
import { useTheme } from '../../theme/ThemeProvider';
import {
  DIMENSION_COLORS,
  DIMENSION_KEY_TO_LABEL,
  HIGH_IMPACT_THRESHOLD,
  type DimensionLabel,
} from '../../constants/analysis';
import {
  fetchAnalysisOverview,
  fetchDimensionDetail,
  type AnalysisOverview,
  type DimensionDetail,
  type TopNewsItem,
  type TrendPoint,
} from '../../api/analysis';
import { getErrorMessage } from '../../api/client';
import { DIMENSION_CONTENT } from './analysisData';
import { fetchInsights, type InsightListItem } from '../../api/insight';
import { DIMENSION_CATEGORIES, importanceMeta } from '../../constants/insight';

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

export function AnalysisPage() {
  const { tab } = useParams();
  const { theme } = useTheme();
  const palette = getChartTheme(theme);
  const dimKey = TAB_KEYS.find((k) => k === tab);

  return dimKey ? <DimensionTab dimKey={dimKey} palette={palette} /> : <HomeTab palette={palette} />;
}

/* ---------------- 首页：hero + 四大分析维度概览（2x2 卡片） ---------------- */

/** 概览卡片图表形态（对应模板：竖向柱 / 月度柱 / 环形 / 横向条形） */
type CardChartKind = 'region-vertical' | 'monthly' | 'region-donut' | 'region-horizontal';

const CARD_CHARTS: Record<(typeof TAB_KEYS)[number], { title: string; kind: CardChartKind }> = {
  policy: { title: '政策与合规资讯 · 区域分布（条）', kind: 'region-vertical' },
  market: { title: '近 12 个月市场资讯量（条）', kind: 'monthly' },
  industry: { title: '行业与竞品资讯 · 区域占比', kind: 'region-donut' },
  project: { title: '项目与机会资讯 · 区域分布（条）', kind: 'region-horizontal' },
};

function HomeTab({ palette }: { palette: ChartPalette }) {
  const navigate = useNavigate();
  const [data, setData] = useState<AnalysisOverview | null>(null);
  const [details, setDetails] = useState<Partial<Record<DimensionLabel, DimensionDetail>>>({});
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    fetchAnalysisOverview()
      .then((d) => { if (!cancelled) setData(d); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    // 四个维度明细用于卡片图表；单个失败不影响整页
    Promise.all(
      TAB_KEYS.map((key) =>
        Promise.resolve()
          .then(() => fetchDimensionDetail(DIMENSION_KEY_TO_LABEL[key]))
          .catch(() => null),
      ),
    ).then((list) => {
      if (cancelled) return;
      const map: Partial<Record<DimensionLabel, DimensionDetail>> = {};
      list.forEach((detail, i) => {
        if (detail) map[DIMENSION_KEY_TO_LABEL[TAB_KEYS[i]]] = detail;
      });
      setDetails(map);
    });
    return () => { cancelled = true; };
  }, []);

  if (loading) return <PageSpin />;
  if (error) return <EmptyState title="分析数据加载失败" description={error} />;
  if (!data || data.total === 0) {
    return (
      <EmptyState
        title="暂无分析数据"
        description="AI 加工尚未生成分析内容；信源采集与 AI 分析完成后，这里会展示四维度统计看板。"
      />
    );
  }

  /** 联动：点击计数 / 图表元素 / 重点关注 → 资讯中心带筛选条件 */
  const goNews = (params: Record<string, string>) => {
    const qs = new URLSearchParams(params).toString();
    navigate(`/news?${qs}`);
  };

  return (
    <>
      {/* hero 横幅 */}
      <div className="analysis-hero">
        <img src={HERO_IMG} alt="全球储能市场分析" />
        <div className="analysis-hero-mask" />
        <div className="analysis-hero-body">
          <h2>四大分析维度概览</h2>
          <p>
            基于全球信源持续采集的市场情报，AI 生成政策、市场、竞品与项目四个维度的结构化分析，
            支撑储能业务出海决策。已分析 {data.total} 条资讯，其中高影响力 {data.highImpactCount} 条。
          </p>
          <Button className="hero-enter-btn" size="large" onClick={() => navigate('/analysis/policy')}>
            进入政策与合规 <ArrowRightOutlined />
          </Button>
        </div>
      </div>

      {/* 2x2 维度概览卡片（点击计数 / 图表 / 重点关注联动资讯中心） */}
      <div className="dimension-overview" data-testid="dimension-overview">
        {TAB_KEYS.map((key) => {
          const label = DIMENSION_KEY_TO_LABEL[key];
          const content = DIMENSION_CONTENT.find((d) => d.key === key);
          if (!content) return null;
          const count = data.dimensionCounts[label] ?? 0;
          const detail = details[label];
          const conf = KPI_ICONS[key];
          const color = DIMENSION_COLORS[label] ?? '#2f6bff';
          const chartConf = CARD_CHARTS[key];
          const chartOption = detail
            ? overviewCardOption(chartConf.kind, detail, color, palette)
            : null;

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
                <span
                  className="dimension-card-count"
                  role="button"
                  tabIndex={0}
                  aria-label={`${label} ${count} 条`}
                  style={{ color }}
                  onClick={() => goNews({ dim: label })}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      goNews({ dim: label });
                    }
                  }}
                >
                  {count}<small> 条在跟踪</small>
                </span>
                <AiTag />
              </div>
              <p className="dimension-card-desc">{content.description}</p>
              <div className="dimension-card-body">
                <div className="dimension-card-chart">
                  <h4>{chartConf.title}</h4>
                  {!detail ? (
                    <div className="chart-placeholder">统计生成中…</div>
                  ) : chartOption ? (
                    <LazyChart
                      height={200}
                      option={chartOption}
                      onEvents={{
                        click: (p) => {
                          if (chartConf.kind === 'monthly') goNews({ dim: label });
                          else if (p.name && p.name !== '其他') goNews({ dim: label, region: p.name });
                        },
                      }}
                    />
                  ) : (
                    <div className="chart-placeholder">暂无统计</div>
                  )}
                </div>
                <div className="focus-box">
                  <b>重点关注</b>
                  <ul className="focus-list">
                    {(detail?.dailyBrief?.focusItems?.length
                      ? detail.dailyBrief.focusItems
                      : content.focus
                    ).map((item) => (
                      <li
                        key={item}
                        role="button"
                        tabIndex={0}
                        onClick={() => goNews({ dim: label, q: item })}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            goNews({ dim: label, q: item });
                          }
                        }}
                      >
                        {item}
                      </li>
                    ))}
                  </ul>
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </>
  );
}

/* ---------------- 维度子页：统计 + 图表 + Top 资讯联动 ---------------- */

function DimensionTab({ dimKey, palette }: { dimKey: string; palette: ChartPalette }) {
  const label = DIMENSION_KEY_TO_LABEL[dimKey];
  const navigate = useNavigate();
  const [detail, setDetail] = useState<DimensionDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    setDetail(null);
    setError(null);
    setLoading(true);
    fetchDimensionDetail(label)
      .then((d) => { if (!cancelled) setDetail(d); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, [label]);

  if (loading) return <PageSpin />;
  if (error) return <EmptyState title="分析数据加载失败" description={error} />;
  if (!detail || detail.total === 0) {
    return (
      <EmptyState
        title={`${label} · 暂无分析数据`}
        description="AI 尚未生成该维度的分析内容，可稍后再来查看，或先去资讯中心浏览原始资讯。"
      />
    );
  }

  const content = DIMENSION_CONTENT.find((d) => d.key === dimKey);
  const goNews = (params: Record<string, string>) => {
    const qs = new URLSearchParams(params).toString();
    navigate(`/news?${qs}`);
  };

  const hasRegion = Object.keys(detail.regionCounts).length > 0;
  const hasMonthly = detail.monthly.length > 0;

  return (
    <>
      <div className="dim-head">
        <h2>{label}</h2>
        <AiTag />
      </div>

      {/* 关键指标（真实统计） */}
      <div className="dim-section">
        <h3>关键指标</h3>
        <div className="dim-metrics">
          <div className="dim-metric">
            <div className="v">{detail.total}<small> 条</small></div>
            <div className="l">在跟踪资讯</div>
            <div className="n">AI 已分析并归入本维度</div>
          </div>
          <div className="dim-metric">
            <div className="v">{detail.highImpactCount}<small> 条</small></div>
            <div className="l">高影响力资讯</div>
            <div className="n">重要性评分 ≥ {HIGH_IMPACT_THRESHOLD} 分</div>
          </div>
          <div className="dim-metric">
            <div className="v">{detail.regionCount}<small> 个</small></div>
            <div className="l">覆盖区域</div>
            <div className="n">平均重要性 {Math.round(detail.avgScore)} 分</div>
          </div>
        </div>
      </div>

      {/* 维度概览（当日有 AI 综述用动态导语 + 洞察，否则回退静态文案） */}
      {(detail.dailyBrief || content) && (
        <div className="dim-section">
          <h3 className="dim-brief-head">
            维度概览
            {detail.dailyBrief ? (
              <>
                <span className="dim-brief-date">{detail.dailyBrief.date} AI 综述</span>
                <AiTag />
              </>
            ) : null}
          </h3>
          <p>{detail.dailyBrief ? detail.dailyBrief.summary : content?.overview}</p>
          {detail.dailyBrief?.keyInsights?.length ? (
            <ul className="dim-insights">
              {detail.dailyBrief.keyInsights.map((insight) => (
                <li key={insight}>{insight}</li>
              ))}
            </ul>
          ) : null}
        </div>
      )}

      {/* 重点关注（AI 综述优先，点击联动资讯中心搜索） */}
      {(detail.dailyBrief?.focusItems?.length || content) && (
        <div className="dim-section">
          <h3 className="dim-brief-head">
            重点关注
            {detail.dailyBrief?.focusItems?.length ? <AiTag /> : null}
          </h3>
          <div className="dim-focus-box">
            <ul className="focus-list">
              {(detail.dailyBrief?.focusItems?.length
                ? detail.dailyBrief.focusItems
                : content?.focus ?? []
              ).map((item) => (
                <li
                  key={item}
                  role="button"
                  tabIndex={0}
                  onClick={() => goNews({ dim: label, q: item })}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      goNews({ dim: label, q: item });
                    }
                  }}
                >
                  {item}
                </li>
              ))}
            </ul>
          </div>
        </div>
      )}

      {/* 事件情报（AI 实质性分析，按本维度归类的事件级 Insight） */}
      <DimensionInsights dimKey={dimKey} />

      <div className="chart-grid">
        {hasRegion && (
          <div className="chart-card">
            <div className="chart-card-head">
              <h3>{label} · 区域分布</h3>
              <AiTag />
            </div>
            <LazyChart
              height={240}
              option={regionBarOption(detail.regionCounts, palette)}
              onEvents={{
                click: (p) => p.name && goNews({ dim: label, region: p.name }),
              }}
            />
          </div>
        )}

        {hasMonthly && (
          <div className="chart-card">
            <div className="chart-card-head">
              <h3>近 12 个月{label}资讯量</h3>
              <AiTag />
            </div>
            <LazyChart
              height={240}
              option={dimensionMonthlyOption(detail.monthly, DIMENSION_COLORS[label] ?? '#2f6bff', palette)}
            />
          </div>
        )}
      </div>

      {/* Top10 高重要性资讯（点击联动资讯中心） */}
      {detail.topNews.length > 0 && (
        <div className="dim-section">
          <h3>高重要性资讯 Top{detail.topNews.length}</h3>
          <TopNewsList items={detail.topNews} onItemClick={(item) => goNews({ dim: label, q: item.title })} />
        </div>
      )}
    </>
  );
}

/* ---------------- 维度事件情报（AI 实质性分析，v2.0 文档 5.2 四维度归类） ---------------- */

/** 维度子页内嵌的事件情报区：取该维度分类下的 Insight，P1 优先，点击进 A–I 详情 */
function DimensionInsights({ dimKey }: { dimKey: string }) {
  const navigate = useNavigate();
  const [items, setItems] = useState<InsightListItem[] | null>(null);

  useEffect(() => {
    let cancelled = false;
    // 单次拉取全量可发布情报（量级小），前端按维度分类过滤，避免多分类多次请求
    fetchInsights({ page: 1, size: 100 })
      .then((d) => { if (!cancelled) setItems(d.items); })
      .catch(() => { if (!cancelled) setItems([]); });
    return () => { cancelled = true; };
  }, []);

  if (items === null) return null;
  const categories = DIMENSION_CATEGORIES[dimKey] ?? [];
  const matched = items
    .filter((i) => categories.includes((i.category ?? '').trim()))
    .sort((a, b) => (a.importance ?? 'P9').localeCompare(b.importance ?? 'P9'));
  if (matched.length === 0) return null;

  return (
    <div className="dim-section" data-testid={`dimension-insights-${dimKey}`}>
      <h3 className="dim-brief-head">
        事件情报 · {matched.length} 条
        <span className="dim-brief-date">AI 实质性分析</span>
        <AiTag />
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

/* ---------------- Top 资讯列表（首页 Top5 / 维度子页 Top10 复用） ---------------- */

function TopNewsList({
  items,
  onItemClick,
}: {
  items: TopNewsItem[];
  onItemClick: (item: TopNewsItem) => void;
}) {
  return (
    <ol className="top-news-list" data-testid="top-news-list">
      {items.map((item, idx) => (
        <li
          key={item.articleId}
          className="top-news-item"
          role="button"
          tabIndex={0}
          onClick={() => onItemClick(item)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              onItemClick(item);
            }
          }}
        >
          <span className="top-news-rank">{idx + 1}</span>
          <div className="top-news-main">
            <div className="top-news-title">{item.title}</div>
            <div className="top-news-meta">
              {item.region && <span className="meta-tag">{item.region}</span>}
              {item.sourceName && <span>{item.sourceName}</span>}
              {item.publishDate && <span>{item.publishDate}</span>}
            </div>
          </div>
          {item.importanceScore != null && (
            <span
              className={`top-news-score${item.importanceScore >= HIGH_IMPACT_THRESHOLD ? ' high' : ''}`}
            >
              {item.importanceScore}分
            </span>
          )}
        </li>
      ))}
    </ol>
  );
}

/* ---------------- 图表 option 构建（真实统计 + 主题色） ---------------- */

function commonAxis(palette: ChartPalette) {
  return {
    axisLine: { lineStyle: { color: palette.line } },
    axisTick: { show: false },
    axisLabel: { color: palette.label, fontSize: 11 },
    splitLine: { lineStyle: { color: palette.line, type: 'dashed' as const } },
  };
}

/** 概览卡片图表：按形态构建（无数据返回 null，由调用方展示占位） */
function overviewCardOption(
  kind: CardChartKind,
  detail: DimensionDetail,
  color: string,
  palette: ChartPalette,
): Record<string, unknown> | null {
  const hasRegion = Object.keys(detail.regionCounts).length > 0;
  switch (kind) {
    case 'region-vertical':
      return hasRegion ? regionVerticalBarOption(detail.regionCounts, color, palette) : null;
    case 'monthly':
      return detail.monthly.length > 0 ? dimensionMonthlyOption(detail.monthly, color, palette) : null;
    case 'region-donut':
      return hasRegion ? regionDonutOption(detail.regionCounts, detail.total, color, palette) : null;
    case 'region-horizontal':
      return hasRegion ? regionBarOption(detail.regionCounts, palette, color) : null;
  }
}

/** 区域分布竖向柱图（概览卡片） */
function regionVerticalBarOption(
  regionCounts: Record<string, number>,
  color: string,
  palette: ChartPalette,
) {
  const rows = Object.entries(regionCounts).sort((a, b) => b[1] - a[1]);
  return {
    grid: { left: 36, right: 12, top: 26, bottom: 26 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: rows.map(([r]) => r), ...commonAxis(palette), splitLine: { show: false } },
    yAxis: { type: 'value', ...commonAxis(palette), axisLine: { show: false } },
    series: [
      {
        type: 'bar',
        data: rows.map(([, c]) => c),
        barWidth: 14,
        itemStyle: { color, borderRadius: [3, 3, 0, 0] },
      },
    ],
  };
}

/** 区域分布横向条形图（count 降序） */
function regionBarOption(regionCounts: Record<string, number>, palette: ChartPalette, color = '#2f6bff') {
  const rows = Object.entries(regionCounts).sort((a, b) => b[1] - a[1]);
  return {
    grid: { left: 60, right: 40, top: 24, bottom: 28 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'value', ...commonAxis(palette), axisLine: { show: false } },
    yAxis: {
      type: 'category',
      inverse: true,
      data: rows.map(([r]) => r),
      ...commonAxis(palette),
      splitLine: { show: false },
    },
    series: [
      {
        type: 'bar',
        data: rows.map(([, c]) => c),
        barWidth: 14,
        itemStyle: { color, borderRadius: [0, 4, 4, 0] },
        label: { show: true, position: 'right' as const, color: palette.label, fontSize: 11 },
      },
    ],
  };
}

/** 区域占比环形图（Top5 区域 + 其他，中心显示维度总量） */
function regionDonutOption(
  regionCounts: Record<string, number>,
  total: number,
  color: string,
  palette: ChartPalette,
) {
  const rows = Object.entries(regionCounts).sort((a, b) => b[1] - a[1]);
  const top = rows.slice(0, 5).map(([name, value]) => ({ name, value }));
  const rest = rows.slice(5).reduce((sum, [, c]) => sum + c, 0);
  const alphas = [1, 0.82, 0.66, 0.52, 0.4];
  return {
    tooltip: { trigger: 'item', formatter: '{b}: {c} 条' },
    legend: { bottom: 0, itemWidth: 10, textStyle: { color: palette.label, fontSize: 11 } },
    title: {
      text: `${total}\n总资讯`,
      left: 'center',
      top: '34%',
      textStyle: { color: '#17233d', fontSize: 14, fontWeight: 700, lineHeight: 18 },
    },
    series: [
      {
        type: 'pie',
        radius: ['46%', '70%'],
        center: ['50%', '42%'],
        avoidLabelOverlap: true,
        label: { show: false },
        data: [
          ...top.map((d, i) => ({ ...d, itemStyle: { color: withAlpha(color, alphas[i] ?? 0.4) } })),
          ...(rest > 0 ? [{ name: '其他', value: rest, itemStyle: { color: withAlpha(color, 0.24) } }] : []),
        ],
      },
    ],
  };
}

function withAlpha(hex: string, alpha: number): string {
  const n = parseInt(hex.replace('#', ''), 16);
  return `rgba(${(n >> 16) & 255}, ${(n >> 8) & 255}, ${n & 255}, ${alpha})`;
}

/** 单维度月度柱图 */
function dimensionMonthlyOption(monthly: TrendPoint[], color: string, palette: ChartPalette) {
  const months = sortedMonths(monthly);
  const counts = months.map((m) => monthly.find((p) => p.month === m)?.count ?? 0);
  return {
    grid: { left: 40, right: 16, top: 24, bottom: 28 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: months, ...commonAxis(palette), splitLine: { show: false } },
    yAxis: { type: 'value', ...commonAxis(palette), axisLine: { show: false } },
    series: [
      {
        type: 'bar',
        data: counts,
        barWidth: 14,
        itemStyle: { color, borderRadius: [4, 4, 0, 0] },
      },
    ],
  };
}

function sortedMonths(monthly: TrendPoint[]): string[] {
  return Array.from(new Set(monthly.map((p) => p.month))).sort();
}
