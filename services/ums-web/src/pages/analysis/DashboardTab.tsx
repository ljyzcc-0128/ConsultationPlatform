import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { RobotOutlined } from '@ant-design/icons';
import { LazyChart } from '../../components/LazyChart';
import { EmptyState } from '../../components/EmptyState';
import { type ChartPalette } from '../../theme/chartTheme';
import { fetchInsightStats, type InsightStats } from '../../api/insight';
import { getErrorMessage } from '../../api/client';
import { importanceMeta, label, POLICY_STATUS_LABELS, PUBLISH_STATUS_META } from '../../constants/insight';

/**
 * 分析中心首页：事件情报聚合 dashboard。
 * 数据全部来自 /api/v1/insights/stats（AI 实质性分析生成的事件级情报），
 * 无静态文案兜底——库中没有情报时展示空态引导。
 */
export function DashboardTab({ palette }: { palette: ChartPalette }) {
  const navigate = useNavigate();
  const [data, setData] = useState<InsightStats | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    fetchInsightStats()
      .then((d) => { if (!cancelled) setData(d); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, []);

  if (loading) {
    return (
      <div style={{ display: 'flex', justifyContent: 'center', padding: 96 }}>
        <div className="ant-spin ant-spin-lg ant-spin-spinning"><span className="ant-spin-dot ant-spin-dot-spin"><i /><i /><i /><i /></span></div>
      </div>
    );
  }
  if (error) return <EmptyState title="情报数据加载失败" description={error} />;
  if (!data || data.total === 0) {
    return (
      <EmptyState
        title="暂无行业情报"
        description="AI 尚未对采集资讯生成实质性分析情报。管理员在管理后台触发情报生成后，这里会呈现事件级聚合看板。"
      />
    );
  }

  const p1 = data.byImportance['P1'] ?? 0;
  const latestMonth = data.monthly.length > 0 ? data.monthly[data.monthly.length - 1] : null;
  const thisMonthCount = latestMonth ? latestMonth.count : 0;

  const goDetail = (insightId: string) => navigate(`/analysis/insights/${insightId}`);
  const goList = (params: Record<string, string>) => {
    const qs = new URLSearchParams(params).toString();
    navigate(`/analysis/insights${qs ? `?${qs}` : ''}`);
  };

  return (
    <div className="insight-dashboard" data-testid="insight-dashboard">
      <div className="dashboard-head">
        <div>
          <h2>事件情报总览</h2>
          <p>
            以独立事件为核心单位的 BESS 行业情报：AI 对采集资讯执行事实提取、核查与实质性分析，
            按重要度、政策状态、分类沉淀结构化数据。
          </p>
        </div>
        <span className="ai-tag"><RobotOutlined /> AI 生成</span>
      </div>

      {/* KPI 行 */}
      <div className="dashboard-kpis" data-testid="dashboard-kpis">
        <div className="dashboard-kpi">
          <div className="v">{data.total}</div>
          <div className="l">情报总数</div>
          <div className="n">已生成且可见的事件级情报</div>
        </div>
        <div className="dashboard-kpi">
          <div className="v" style={{ color: '#dc2626' }}>{p1}</div>
          <div className="l">P1 重大情报</div>
          <div className="n">可能显著改变需求或竞争格局</div>
        </div>
        <div className="dashboard-kpi">
          <div className="v" style={{ color: '#16a34a' }}>{data.readyCount}</div>
          <div className="l">可发布情报</div>
          <div className="n">含有限发布，核心事实有据可查</div>
        </div>
        <div className="dashboard-kpi">
          <div className="v">{data.countryCount}</div>
          <div className="l">覆盖国家</div>
          <div className="n">近12月新增 {thisMonthCount} 条（{latestMonth?.month ?? '—'}）</div>
        </div>
      </div>

      {/* 图表区：趋势 + 重要度 */}
      <div className="dashboard-charts">
        <div className="chart-card">
          <div className="chart-card-head">
            <h3>近 12 个月情报生成趋势</h3>
            <span className="ai-tag"><RobotOutlined /> AI 生成</span>
          </div>
          <LazyChart height={240} option={monthlyOption(data, palette)} />
        </div>
        <div className="chart-card">
          <div className="chart-card-head">
            <h3>重要度分布</h3>
          </div>
          <LazyChart
            height={240}
            option={importanceDonutOption(data, palette)}
            onEvents={{ click: (p: { name?: string }) => goList({ importance: (p.name ?? '').slice(0, 2) }) }}
          />
        </div>
      </div>

      {/* 分类 / 政策状态 / 区域 */}
      <div className="dashboard-charts three">
        <div className="chart-card">
          <div className="chart-card-head"><h3>分类分布</h3></div>
          <LazyChart height={220} option={hBarOption(data.byCategory, palette, '#2f6bff')} />
        </div>
        <div className="chart-card">
          <div className="chart-card-head"><h3>政策状态分布</h3></div>
          <LazyChart height={220} option={hBarOption(translateKeys(data.byPolicyStatus, POLICY_STATUS_LABELS), palette, '#16a34a')} />
        </div>
        <div className="chart-card">
          <div className="chart-card-head"><h3>区域分布</h3></div>
          <LazyChart height={220} option={hBarOption(data.byRegion, palette, '#d97706')} />
        </div>
      </div>

      {/* 最新情报列表 */}
      <div className="dim-section">
        <h3>最新事件情报</h3>
        <div className="insight-latest-list">
          {data.latest.map((item) => {
            const imp = importanceMeta(item.importance);
            const pub = item.publishStatus ? PUBLISH_STATUS_META[item.publishStatus] : null;
            return (
              <button
                type="button"
                key={item.insightId}
                className="insight-latest-item"
                data-testid="insight-latest-item"
                onClick={() => goDetail(item.insightId)}
              >
                <span className="insight-badge" style={{ background: `${imp.color}1a`, color: imp.color }}>
                  {item.importance ?? 'P-'}
                </span>
                <div className="insight-latest-main">
                  <div className="insight-latest-title">{item.title}</div>
                  <div className="insight-latest-meta">
                    {item.region && <span className="meta-tag">{item.region}{item.country ? ` · ${item.country}` : ''}</span>}
                    {item.category && <span>{item.category}</span>}
                    {item.eventDate && <span>{item.eventDate}</span>}
                    {item.policyStatus && <span>{label(POLICY_STATUS_LABELS, item.policyStatus)}</span>}
                  </div>
                </div>
                {pub && <span className="insight-badge outline" style={{ color: pub.color, borderColor: pub.color }}>{pub.label}</span>}
              </button>
            );
          })}
        </div>
        <button type="button" className="dashboard-more" onClick={() => goList({})}>
          查看全部情报 →
        </button>
      </div>
    </div>
  );
}

/* ---------------- 图表 option ---------------- */

function axisStyle(palette: ChartPalette) {
  return {
    axisLine: { lineStyle: { color: palette.line } },
    axisTick: { show: false },
    axisLabel: { color: palette.label, fontSize: 11 },
    splitLine: { lineStyle: { color: palette.line, type: 'dashed' as const } },
  };
}

function monthlyOption(data: InsightStats, palette: ChartPalette) {
  const months = data.monthly.map((m) => m.month);
  return {
    grid: { left: 40, right: 16, top: 24, bottom: 28 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: months, ...axisStyle(palette), splitLine: { show: false } },
    yAxis: { type: 'value', ...axisStyle(palette), axisLine: { show: false } },
    series: [{
      type: 'bar',
      data: data.monthly.map((m) => m.count),
      barWidth: 14,
      itemStyle: { color: '#2f6bff', borderRadius: [4, 4, 0, 0] },
    }],
  };
}

function importanceDonutOption(data: InsightStats, palette: ChartPalette) {
  const colors: Record<string, string> = { P1: '#dc2626', P2: '#d97706', P3: '#64748b' };
  const rows = Object.entries(data.byImportance);
  return {
    tooltip: { trigger: 'item', formatter: '{b}: {c} 条' },
    legend: { bottom: 0, itemWidth: 10, textStyle: { color: palette.label, fontSize: 11 } },
    title: {
      text: `${data.total}\n情报总数`,
      left: 'center',
      top: '34%',
      textStyle: { color: '#17233d', fontSize: 14, fontWeight: 700, lineHeight: 18 },
    },
    series: [{
      type: 'pie',
      radius: ['46%', '70%'],
      center: ['50%', '42%'],
      label: { show: false },
      data: rows.map(([k, v]) => ({
        name: k,
        value: v,
        itemStyle: { color: colors[k] ?? '#94a3b8' },
      })),
    }],
  };
}

function hBarOption(counts: Record<string, number>, palette: ChartPalette, color: string) {
  const rows = Object.entries(counts).sort((a, b) => b[1] - a[1]).slice(0, 8);
  return {
    grid: { left: 96, right: 36, top: 8, bottom: 22 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'value', ...axisStyle(palette), axisLine: { show: false } },
    yAxis: {
      type: 'category',
      inverse: true,
      data: rows.map(([k]) => k),
      ...axisStyle(palette),
      splitLine: { show: false },
      axisLabel: { color: palette.label, fontSize: 11, width: 88, overflow: 'truncate' as const },
    },
    series: [{
      type: 'bar',
      data: rows.map(([, c]) => c),
      barWidth: 12,
      itemStyle: { color, borderRadius: [0, 4, 4, 0] },
      label: { show: true, position: 'right' as const, color: palette.label, fontSize: 11 },
    }],
  };
}

function translateKeys(counts: Record<string, number>, map: Record<string, string>): Record<string, number> {
  const result: Record<string, number> = {};
  for (const [k, v] of Object.entries(counts)) {
    result[map[k] ?? k] = (result[map[k] ?? k] ?? 0) + v;
  }
  return result;
}
