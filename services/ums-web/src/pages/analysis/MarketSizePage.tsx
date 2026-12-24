import { lazy, Suspense, useEffect, useMemo, useState } from 'react';
import { Select, Skeleton, Spin } from 'antd';
import {
  BarChartOutlined,
  FundOutlined,
  GlobalOutlined,
  LineChartOutlined,
  PieChartOutlined,
  RobotOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import { LazyChart } from '../../components/LazyChart';
import { getErrorMessage } from '../../api/client';
import {
  fetchMarketOverview,
  type AnalysisInsight,
  type Forecast,
  type MarketObservation,
  type MarketOverview,
  type MarketProduct,
} from '../../api/market';
import './market-size.css';

/** 世界地图图表（含 1MB GeoJSON）按需懒加载，避免进主包 */
const WorldMapChart = lazy(() => import('../../components/WorldMapChart'));

/** 归一区域名 → 世界地图 geo 名称（Natural Earth 英文名），用于地图着色与点击联动 */
const MAP_NAME: Record<string, string> = {
  中国: 'China',
  沙特阿拉伯: 'Saudi Arabia',
  澳大利亚: 'Australia',
  智利: 'Chile',
  泰国: 'Thailand',
  土耳其: 'Turkey',
  英国: 'United Kingdom',
  法国: 'France',
  德国: 'Germany',
  西班牙: 'Spain',
  意大利: 'Italy',
  荷兰: 'Netherlands',
  印度: 'India',
  日本: 'Japan',
  韩国: 'Korea',
  越南: 'Vietnam',
  巴西: 'Brazil',
  美国: 'United States',
  阿联酋: 'United Arab Emirates',
  南非: 'South Africa',
};

/**
 * 市场规模与趋势页（分析中心·市场规模与趋势维度，挂载在 /analysis/market）。
 * 口径：全部来自信源事件聚合（cp_competitor_event，is_demo=0）——主口径为「签约/中标容量」，
 * 区域/事件类型结构/细分结构/市场结构/月度趋势均由事件容量聚合；产品容量段读 cp_product_spec；
 * 市场观察取每日分析 + 事件级洞察。不生成任何演示数据。
 *
 * 版式对齐设计稿：紧凑信息型看板——
 * 1. 页头（面包屑 + 标题 + 时间/区域/细分行内筛选 + 数据口径胶囊）
 * 2. KPI ×4（图标 + 标签 + 大数字 + 右侧同比/口径）
 * 3. 各区域市场规模对比（排名徽标 + 横向占比条 + 规模 + 占比）
 * 4. 三栏：市场结构（事件类型 × 细分 100% 堆叠）| 产品容量段表 | 月度趋势（柱+线）
 * 5. 市场观察（要点式，句首加粗）
 */

/** 时间窗口四档（value 为后端 range 参数） */
const RANGES = [
  { value: '30d', label: '近30天' },
  { value: '90d', label: '近90天' },
  { value: '365d', label: '近一年' },
  { value: 'all', label: '全部' },
];
/** 细分口径（与后端 SEGMENTS 一致），市场结构堆叠条按此顺序 */
const SEGMENT_ORDER = ['大储', '工商储', '户储'];
const SEGMENT_COLORS: Record<string, string> = { 大储: '#166534', 工商储: '#4ade80', 户储: '#a7f3d0' };
const SEGMENT_TEXT: Record<string, string> = { 大储: '#ffffff', 工商储: '#14532d', 户储: '#14532d' };
const ALL = '全部';

/** MWh → GWh 文本（2 位小数） */
const gwh = (mwh: number) => (mwh / 1000).toFixed(2);

/** 容量段文本：容量值 + 单位（如 6.25 MWh） */
const capLabel = (p: MarketProduct) =>
  p.capacityValue != null ? `${p.capacityValue} ${p.capacityUnit ?? ''}`.trim() : '—';

/** 行内加粗（**text**）渲染 */
function Inline({ text }: { text: string }) {
  return (
    <>
      {text.split(/(\*\*[^*]+\*\*)/g).filter(Boolean).map((part, i) =>
        part.startsWith('**') && part.endsWith('**')
          ? <strong key={i}>{part.slice(2, -2)}</strong>
          : <span key={i}>{part}</span>,
      )}
    </>
  );
}

/** 预测方向 → 配色与箭头（上行红、下行绿、持平灰） */
function directionMeta(direction: string): { color: string; arrow: string } {
  if (direction.includes('上行')) return { color: '#dc2626', arrow: '▲' };
  if (direction.includes('下行')) return { color: '#15803d', arrow: '▼' };
  return { color: '#64748b', arrow: '—' };
}

/** 预测点值文本（值 + 单位；缺失兜底为「—」） */
function fmtPoint(point: number | null, unit: string): string {
  if (point == null) return '—';
  return `${point}${unit ? ` ${unit}` : ''}`;
}

/** 预测区间文本（[下限, 上限] + 单位；range 为 null 或长度不足兜底为「—」） */
function fmtRange(range: number[] | null, unit: string): string {
  if (!range || range.length < 2) return '—';
  return `${range[0]}–${range[1]}${unit ? ` ${unit}` : ''}`;
}

/** 置信度文本（0-1 → 百分比；缺失兜底为「—」） */
function fmtConfidence(confidence: number | null): string {
  if (confidence == null) return '—';
  return `${Math.round(confidence * 100)}%`;
}

/** AI 要点列表（驱动因素/风险提示/建议动作；空数组兜底） */
function AiBulletList({ items }: { items: string[] }) {
  if (!items || items.length === 0) return <p className="mkt-empty">暂无</p>;
  return <ul className="mkt-ai-list">{items.map((t, i) => <li key={i}>{t}</li>)}</ul>;
}

/** AI 市场趋势研判卡（analysis 非空时展示；含预测概览与生成溯源） */
function AiInsightCard({ insight }: { insight: AnalysisInsight }) {
  const forecast = insight.forecast;
  const generatedAt = insight.generatedAt
    ? dayjs(insight.generatedAt).format('YYYY-MM-DD HH:mm')
    : null;
  return (
    <div className="mkt-ai" data-testid="market-ai-insight">
      <div className="mkt-ai-head">
        <span className="mkt-ai-badge"><RobotOutlined /> AI 研判</span>
        <h4 className="mkt-ai-headline">{insight.headline}</h4>
      </div>
      <p className="mkt-ai-judgment">{insight.judgment}</p>
      <p className="mkt-ai-body">{insight.analysis}</p>
      {forecast && (
        <div className="mkt-ai-forecast">
          <span className="mkt-ai-forecast-label">预测视野：{forecast.horizon}</span>
          {forecast.items.length > 0 && (
            <span className="mkt-ai-chips">
              {forecast.items.map((it, i) => (
                <span className="mkt-ai-chip" key={i}>
                  {it.metric}
                  <b style={{ color: directionMeta(it.direction).color }}>
                    {directionMeta(it.direction).arrow} {it.direction}
                  </b>
                </span>
              ))}
            </span>
          )}
        </div>
      )}
      <div className="mkt-ai-cols">
        <div className="mkt-ai-col">
          <p className="mkt-ai-col-title">驱动因素</p>
          <AiBulletList items={insight.drivers} />
        </div>
        <div className="mkt-ai-col">
          <p className="mkt-ai-col-title is-risk">风险提示</p>
          <AiBulletList items={insight.risks} />
        </div>
        <div className="mkt-ai-col">
          <p className="mkt-ai-col-title is-action">建议动作</p>
          <AiBulletList items={insight.actions} />
        </div>
      </div>
      {(insight.annotations.length > 0 || insight.aiModel || generatedAt) && (
        <div className="mkt-ai-foot">
          {insight.annotations.map((a, i) => (
            <span className="mkt-ai-ann" key={i}>{a.text}</span>
          ))}
          <span className="mkt-ai-source">
            {insight.aiModel}
            {generatedAt ? ` · ${generatedAt}` : ''}
          </span>
        </div>
      )}
    </div>
  );
}

/** 市场规模预测卡（顶层 forecast 非空时展示；含口径说明与情景） */
function ForecastCard({ forecast }: { forecast: Forecast }) {
  return (
    <section className="mkt-section" data-testid="market-forecast">
      <div className="mkt-sec-head">
        <span className="mkt-sec-icon"><LineChartOutlined /></span>
        <h3 className="mkt-sec-title">市场规模预测</h3>
        <p className="mkt-sec-sub">AI 预测视野：{forecast.horizon}</p>
        <span className="mkt-sec-note">{forecast.items.length} 项指标</span>
      </div>
      {forecast.items.length > 0 ? (
        <table className="mkt-pred-table">
          <thead>
            <tr>
              <th>预测指标</th>
              <th>方向</th>
              <th className="num">预测点值</th>
              <th className="num">预测区间</th>
              <th className="num">置信度</th>
              <th>预测依据</th>
            </tr>
          </thead>
          <tbody>
            {forecast.items.map((it, i) => (
              <tr key={i}>
                <td className="mkt-pred-metric">{it.metric}</td>
                <td>
                  <span className="mkt-pred-dir" style={{ color: directionMeta(it.direction).color }}>
                    {directionMeta(it.direction).arrow} {it.direction}
                  </span>
                </td>
                <td className="num">{fmtPoint(it.point, it.unit)}</td>
                <td className="num">{fmtRange(it.range, it.unit)}</td>
                <td className="num">{fmtConfidence(it.confidence)}</td>
                <td className="mkt-pred-basis">{it.basis}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : (
        <p className="mkt-empty">暂无预测条目。</p>
      )}
      {forecast.scenarios.length > 0 && (
        <div className="mkt-scenarios">
          {forecast.scenarios.map((s, i) => (
            <div className="mkt-scenario" key={i}>
              <p className="mkt-scenario-name">{s.name}</p>
              <p className="mkt-scenario-desc">{s.desc}</p>
              {s.trigger && <p className="mkt-scenario-trigger">触发：{s.trigger}</p>}
            </div>
          ))}
        </div>
      )}
      {/* 市场页口径：预测基于信源披露容量，非真实出货/装机 */}
      <p className="mkt-pred-note">口径说明：信源披露容量口径，非真实出货/装机。</p>
    </section>
  );
}

export function MarketSizePage() {
  const [data, setData] = useState<MarketOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [range, setRange] = useState('90d');
  const [region, setRegion] = useState(ALL);
  const [segment, setSegment] = useState(ALL);
  /** 区域下拉候选（仅在未筛选区域时用全量结果刷新，避免筛后收敛） */
  const [regionOptions, setRegionOptions] = useState<string[]>([]);

  useEffect(() => {
    let cancelled = false;
    fetchMarketOverview(
      region === ALL ? undefined : region,
      segment === ALL ? undefined : segment,
      range,
    )
      .then((d) => {
        if (cancelled) return;
        setData(d);
        setError(null);
        if (region === ALL) {
          setRegionOptions(d.regions.map((r) => r.region));
        }
      })
      .catch((e) => {
        if (!cancelled) setError(getErrorMessage(e));
      });
    return () => {
      cancelled = true;
    };
  }, [region, segment, range]);

  const rangeText = RANGES.find((r) => r.value === range)?.label ?? '近90天';
  const kpis = data?.kpis ?? [];
  const categories = data?.categories ?? [];
  const regions = data?.regions ?? [];
  const segments = data?.segments ?? [];
  const structures = data?.structures ?? [];
  const products = data?.products ?? [];
  const trend = data?.trend ?? [];
  /** 全球新增装机真实年度序列（cp_market_metric；无数据为空数组，回退事件口径） */
  const installedTrend = data?.installedTrend ?? [];
  const insights = data?.insights ?? [];
  const observations = data?.observations ?? [];
  /** AI 市场趋势研判（未生成时为 null，回退静态洞察） */
  const analysis = data?.analysis ?? null;
  /** 市场规模预测（未生成时为 null，不展示预测卡） */
  const forecast = data?.forecast ?? null;
  /** KPI 口径标注 */
  const kpiAnnotations = data?.kpiAnnotations ?? [];
  /** 命中 KPI key 的口径标注：挂到对应 KPI 卡 */
  const kpiAnnMap = useMemo(
    () => new Map(kpiAnnotations.map((a) => [a.key, a])),
    [kpiAnnotations],
  );
  /** 未命中任何 KPI 的口径标注：统一在 KPI 区下方列出 */
  const unmatchedAnns = kpiAnnotations.filter((a) => !kpis.some((k) => k.key === a.key));

  const regionTotal = useMemo(() => regions.reduce((s, r) => s + r.mwh, 0), [regions]);

  /** 世界地图：按区域新增容量着色（GWh），仅对有数据的国家标注气泡 */
  const mapOption = useMemo(() => {
    const points = regions
      .map((r) => {
        const geo = MAP_NAME[r.region];
        if (!geo) return null;
        return {
          name: geo,
          value: Number(gwh(r.mwh)),
          cn: r.region,
          sharePct: r.sharePct,
          label: { show: true },
        };
      })
      .filter((d): d is NonNullable<typeof d> => d !== null);
    return {
      tooltip: {
        trigger: 'item',
        formatter: (p: { name: string; data?: { cn?: string; value?: number; sharePct?: number } }) =>
          p.data?.cn
            ? `${p.data.cn}<br/>新增装机 ${p.data.value} GWh（占比 ${p.data.sharePct}%）`
            : p.name,
      },
      visualMap: {
        type: 'piecewise',
        left: 8,
        bottom: 4,
        orient: 'horizontal',
        itemWidth: 11,
        itemHeight: 10,
        itemGap: 8,
        textStyle: { fontSize: 11 },
        pieces: [
          { max: 5, label: '<5', color: '#d6efe0' },
          { min: 5, max: 10, label: '5-10', color: '#86efac' },
          { min: 10, max: 20, label: '10-20', color: '#22c55e' },
          { min: 20, max: 30, label: '20-30', color: '#166534' },
          { min: 30, label: '≥30', color: '#14532d' },
        ],
      },
      series: [
        {
          type: 'map',
          map: 'world',
          roam: false,
          zoom: 1.15,
          itemStyle: { areaColor: '#f1f5f4', borderColor: '#dde6e1', borderWidth: 0.6 },
          emphasis: { itemStyle: { areaColor: '#34d399' }, label: { show: true } },
          select: { disabled: true },
          label: {
            show: false,
            formatter: (p: { data?: { cn?: string; value?: number } }) =>
              p.data?.cn ? `${p.data.cn}\n${p.data.value} GWh` : '',
            backgroundColor: 'rgba(255,255,255,0.95)',
            borderColor: '#dcefe3',
            borderWidth: 1,
            borderRadius: 6,
            padding: [4, 7],
            lineHeight: 14,
            color: '#14532d',
            fontSize: 11,
            fontWeight: 600,
            shadowColor: 'rgba(15,23,42,0.10)',
            shadowBlur: 6,
          },
          data: points,
        },
      ],
    };
  }, [regions]);

  /** 点击地图国家 → 联动区域筛选 */
  const onMapClick = (p: { data?: { cn?: string } }) => {
    if (p.data?.cn) setRegion(p.data.cn);
  };

  /**
   * 全球储能新增装机趋势：优先 cp_market_metric 真实年度序列（含预测基线），
   * 无真实指标时回退事件容量按月汇总（原口径）。
   * 柱=年度新增装机（GWh）；折线=同比增长（回退口径含环比增长）。
   */
  const yearlyTrend = useMemo(() => {
    if (installedTrend.length > 0) {
      return installedTrend.map((p) => ({
        year: p.period,
        value: Number(Number(p.value).toFixed(2)),
        yoy: p.yoyPct,
        mom: null as number | null,
        forecast: p.forecast,
      }));
    }
    const sorted = [...trend].sort((a, b) => a.month.localeCompare(b.month));
    const byYear = new Map<string, number>();
    const momByYear = new Map<string, number[]>();
    let prevMonth: string | null = null;
    let prevMwh: number | null = null;
    for (const t of sorted) {
      const y = t.month.slice(0, 4);
      byYear.set(y, (byYear.get(y) ?? 0) + t.mwh);
      // 年内相邻月份环比（%）
      if (prevMonth && prevMonth.slice(0, 4) === y && prevMwh && prevMwh > 0) {
        const arr = momByYear.get(y) ?? [];
        arr.push(((t.mwh - prevMwh) / prevMwh) * 100);
        momByYear.set(y, arr);
      }
      prevMonth = t.month;
      prevMwh = t.mwh;
    }
    const years = [...byYear.keys()].sort();
    return years.map((y, i) => {
      const v = byYear.get(y) ?? 0;
      const prev = i > 0 ? byYear.get(years[i - 1]) ?? 0 : 0;
      const moms = momByYear.get(y) ?? [];
      return {
        year: y,
        value: Number(gwh(v)),
        yoy: prev > 0 ? Number((((v - prev) / prev) * 100).toFixed(1)) : null,
        mom: moms.length > 0 ? Number((moms.reduce((a, b) => a + b, 0) / moms.length).toFixed(1)) : null,
        forecast: false,
      };
    });
  }, [installedTrend, trend]);

  /** 环比序列是否存在（真实年度序列无环比，仅回退事件口径有） */
  const hasMom = yearlyTrend.some((t) => t.mom != null);

  /** 年度趋势组合图：新增装机柱（浅色虚线=预测基线）+ 同比折线（左轴 GWh，右轴 %） */
  const trendOption = useMemo(() => {
    const series: Record<string, unknown>[] = [
      {
        name: '新增装机 (GWh)',
        type: 'bar',
        barWidth: 30,
        data: yearlyTrend.map((t) => ({
          value: t.value,
          itemStyle: t.forecast
            ? { color: '#86efac', borderColor: '#4ade80', borderWidth: 1, borderType: 'dashed' }
            : { color: '#15803d' },
        })),
        itemStyle: { borderRadius: [4, 4, 0, 0] },
        label: { show: true, position: 'top', fontSize: 11, color: '#14532d', fontWeight: 600 },
      },
      {
        name: '同比增长',
        type: 'line',
        yAxisIndex: 1,
        data: yearlyTrend.map((t) => t.yoy),
        connectNulls: true,
        symbol: 'circle',
        symbolSize: 6,
        lineStyle: { color: '#16a34a', width: 2 },
        itemStyle: { color: '#16a34a' },
      },
    ];
    if (hasMom) {
      series.push({
        name: '环比增长',
        type: 'line',
        yAxisIndex: 1,
        data: yearlyTrend.map((t) => t.mom),
        connectNulls: true,
        symbol: 'circle',
        symbolSize: 6,
        lineStyle: { color: '#86efac', width: 2 },
        itemStyle: { color: '#86efac' },
      });
    }
    return {
      grid: { left: 6, right: 6, top: 34, bottom: 2, containLabel: true },
      tooltip: { trigger: 'axis' },
      legend: {
        data: hasMom ? ['新增装机 (GWh)', '同比增长', '环比增长'] : ['新增装机 (GWh)', '同比增长'],
        right: 0,
        top: 0,
        itemWidth: 12,
        itemHeight: 8,
        textStyle: { fontSize: 11 },
      },
      xAxis: {
        type: 'category',
        data: yearlyTrend.map((t) => t.year),
        axisLabel: { fontSize: 11, formatter: (v: string, i: number) => (yearlyTrend[i]?.forecast ? `${v}(预测)` : v) },
      },
      yAxis: [
        {
          type: 'value',
          name: 'GWh',
          nameTextStyle: { fontSize: 11 },
          axisLabel: { formatter: (v: number) => Number(v).toFixed(2), fontSize: 11 },
        },
        {
          type: 'value',
          name: '%',
          nameTextStyle: { fontSize: 11 },
          min: -20,
          max: 60,
          axisLabel: { formatter: '{value}%', fontSize: 11 },
          splitLine: { show: false },
        },
      ],
      series,
    };
  }, [yearlyTrend, hasMom]);

  /** 市场结构：事件类型 × 细分，透视成 100% 堆叠行（按合计倒序） */
  const structureRows = useMemo(() => {
    const byCat = new Map<string, Record<string, number>>();
    for (const s of structures) {
      const row = byCat.get(s.category) ?? {};
      row[s.segment] = (row[s.segment] ?? 0) + s.mwh;
      byCat.set(s.category, row);
    }
    return [...byCat.entries()]
      .map(([category, row]) => {
        const total = Object.values(row).reduce((a, b) => a + b, 0);
        return { category, row, total };
      })
      .sort((a, b) => b.total - a.total);
  }, [structures]);

  /**
   * 产品容量段分组表行：市场类型（细分）× 容量段。
   * 真实数据仅产品级容量（cp_product_spec：细分 + 容量值/单位），无「容量段」字段，
   * 故容量段取产品容量规格；「新增装机/占比」取事件聚合的真实细分量（segments）。
   * 「同比增长」列对齐例图保留，后端暂未提供该字段 → 暂显示「—」。
   * 市场类型 / 新增装机 / 占比 / 同比增长 按分组 rowspan 合并，容量段逐行展示。
   */
  const capacityRows = useMemo(() => {
    const segStat = new Map(segments.map((s) => [s.segment, s]));
    const order = [...SEGMENT_ORDER];
    for (const p of products) {
      if (p.segment && !order.includes(p.segment)) order.push(p.segment);
    }
    const rows: {
      key: string;
      segment: string;
      span: number;
      isHead: boolean;
      band: string | null;
      sub: string | null;
      mwh: number | null;
      sharePct: number | null;
      /** 同比增长（%）：后端暂未提供，恒为 null → 前端显示「—」 */
      yoy: number | null;
    }[] = [];
    for (const seg of order) {
      const prods = products.filter((p) => (p.segment ?? '') === seg);
      const stat = segStat.get(seg);
      if (prods.length === 0 && !stat) continue;
      const span = Math.max(prods.length, 1);
      const mwh = stat?.mwh ?? null;
      const sharePct = stat?.sharePct ?? null;
      const yoy: number | null = null;
      if (prods.length === 0) {
        rows.push({ key: seg, segment: seg, span, isHead: true, band: null, sub: '暂无产品规格', mwh, sharePct, yoy });
      } else {
        prods.forEach((p, i) =>
          rows.push({
            key: `${seg}-${p.companyName ?? ''}-${p.productName ?? ''}-${i}`,
            segment: seg,
            span,
            isHead: i === 0,
            band: capLabel(p),
            sub: `${p.productName} · ${p.companyName}`,
            mwh,
            sharePct,
            yoy,
          }),
        );
      }
    }
    return rows;
  }, [products, segments]);

  const empty = !data || (regions.length === 0 && categories.length === 0);

  return (
    <div className="cp-page mkt-page" data-testid="market-page">
      {/* 页头：面包屑 + 标题/副标题 + 行内筛选 + 数据口径胶囊 */}
      <div className="mkt-head">
        <div>
          <p className="mkt-crumb">分析中心 / 市场规模与趋势</p>
          <div className="mkt-title-row">
            <span className="mkt-title-icon"><BarChartOutlined /></span>
            <h2 className="mkt-title">市场规模与趋势</h2>
            <p className="mkt-sub">全球储能市场容量、增长与产品结构分析</p>
          </div>
        </div>
        <div className="mkt-filters">
          <span className="mkt-filter" data-testid="market-range">
            <label>时间范围</label>
            <Select
              size="small"
              value={range}
              onChange={setRange}
              options={RANGES.map((r) => ({ value: r.value, label: r.label }))}
            />
          </span>
          <span className="mkt-filter">
            <label>区域</label>
            <Select
              size="small"
              value={region}
              onChange={setRegion}
              options={[ALL, ...regionOptions].map((v) => ({ value: v, label: v }))}
            />
          </span>
          <span className="mkt-filter">
            <label>细分</label>
            <Select
              size="small"
              value={segment}
              onChange={setSegment}
              options={[ALL, ...SEGMENT_ORDER].map((v) => ({ value: v, label: v }))}
            />
          </span>
        </div>
      </div>

      {error && <p className="mkt-empty">{error}</p>}
      {!data && !error && (
        <div style={{ textAlign: 'center', padding: '48px 0' }}>
          <Spin />
        </div>
      )}

      {data && (
        <>
          {/* KPI ×4 */}
          <div className="mkt-kpis" data-testid="market-kpis">
            {kpis.map((k) => {
              const down = k.key === 'mom' && k.value.startsWith('-');
              const ann = kpiAnnMap.get(k.key);
              return (
                <div className="mkt-kpi" key={k.key}>
                  <span className="mkt-kpi-icon">
                    {k.key === 'capacity' ? <FundOutlined /> : k.key === 'mom' ? <LineChartOutlined /> : k.key === 'region' ? <GlobalOutlined /> : <PieChartOutlined />}
                  </span>
                  <div className="mkt-kpi-body">
                    <p className="mkt-kpi-label">
                      {k.label}
                      {ann && <span className="mkt-kpi-ann-mark" title={ann.text}>口径</span>}
                    </p>
                    <div className="mkt-kpi-valrow">
                      <span className="mkt-kpi-value">
                        {k.value}
                        {k.unit && <small className="mkt-kpi-unit">{k.unit}</small>}
                      </span>
                      {k.sub && <span className={`mkt-kpi-chip${down ? ' is-down' : ''}`}>{k.sub}</span>}
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
          {/* 未命中 KPI key 的口径标注：统一在 KPI 区下方列出（kpiAnnotations 为空时不渲染） */}
          {unmatchedAnns.length > 0 && (
            <ul className="mkt-kpi-anns" data-testid="market-kpi-annotations">
              {unmatchedAnns.map((a, i) => (
                <li key={i}><b>{a.key}</b>{a.text}</li>
              ))}
            </ul>
          )}

          {/* 行A：世界地图 + 各区域市场规模对比 */}
          <div className="mkt-row1">
            {/* 全球储能市场规模与增长（世界地图，点击区域联动筛选） */}
            <section className="mkt-section" data-testid="market-map">
              <div className="mkt-sec-head">
                <span className="mkt-sec-icon"><GlobalOutlined /></span>
                <h3 className="mkt-sec-title">全球储能市场规模与增长</h3>
                <p className="mkt-sec-sub">{rangeText}信源事件容量分布</p>
                <span className="mkt-sec-note">点击区域可联动筛选</span>
              </div>
              {regions.length > 0 ? (
                <Suspense fallback={<Skeleton active paragraph={{ rows: 5 }} />}>
                  <WorldMapChart option={mapOption} height={268} onEvents={{ click: onMapClick }} />
                </Suspense>
              ) : (
                <p className="mkt-empty">当前筛选条件下暂无区域容量数据。</p>
              )}
            </section>

            {/* 各区域市场规模对比（排名 + 横向占比条） */}
            <section className="mkt-section" data-testid="market-regions">
            <div className="mkt-sec-head">
              <span className="mkt-sec-icon"><GlobalOutlined /></span>
              <h3 className="mkt-sec-title">各区域市场规模对比</h3>
              <p className="mkt-sec-sub">按信源事件区域归一的新增容量排行</p>
              <span className="mkt-sec-note">已披露容量 {gwh(regionTotal)} GWh</span>
            </div>
            {regions.length > 0 ? (
              <>
                <div className="mkt-region-head">
                  <span>排名</span>
                  <span>区域</span>
                  <span>新增装机规模 (GWh)</span>
                  <span style={{ textAlign: 'right' }}>规模</span>
                  <span style={{ textAlign: 'right' }}>占比</span>
                </div>
                {regions.map((r, i) => (
                  <div className="mkt-region-row" key={r.region}>
                    <span className={`mkt-rank${i === 0 ? ' first' : ''}`}>{i + 1}</span>
                    <span className="mkt-region-name" title={r.region}>{r.region}</span>
                    <span className="mkt-bar-track">
                      <span className="mkt-bar-fill" style={{ width: `${r.sharePct}%` }} />
                    </span>
                    <span className="mkt-region-val">{gwh(r.mwh)} GWh</span>
                    <span className="mkt-region-share">{r.sharePct}%</span>
                  </div>
                ))}
              </>
            ) : (
              <p className="mkt-empty">当前筛选条件下暂无区域容量数据。</p>
            )}
            </section>
          </div>

          {/* 三栏：市场结构 | 产品容量段 | 月度趋势 */}
          <div className="mkt-row2">
            {/* 市场结构：事件类型 × 细分 100% 堆叠 */}
            <section className="mkt-section" data-testid="market-structure">
              <div className="mkt-sec-head">
                <span className="mkt-sec-icon"><BarChartOutlined /></span>
                <h3 className="mkt-sec-title">市场结构</h3>
                <p className="mkt-sec-sub">按事件类型</p>
              </div>
              {structureRows.length > 0 ? (
                <div className="mkt-sec-body">
                  <div className="mkt-stack-legend">
                    {SEGMENT_ORDER.map((s) => (
                      <span className="mkt-leg" key={s}>
                        <span className="mkt-leg-dot" style={{ background: SEGMENT_COLORS[s] }} />
                        {s}
                      </span>
                    ))}
                  </div>
                  {structureRows.map((r) => (
                    <div className="mkt-stack-row" key={r.category}>
                      <span className="mkt-stack-label" title={r.category}>{r.category}</span>
                      <span className="mkt-stack-track">
                        {SEGMENT_ORDER.map((s) => {
                          const v = r.row[s] ?? 0;
                          if (v <= 0) return null;
                          const pct = r.total > 0 ? Math.round((v / r.total) * 100) : 0;
                          return (
                            <span
                              className="mkt-stack-seg"
                              key={s}
                              style={{ width: `${pct}%`, background: SEGMENT_COLORS[s], color: SEGMENT_TEXT[s] }}
                              title={`${s} ${gwh(v)} GWh（${pct}%）`}
                            >
                              {pct >= 8 ? `${pct}%` : ''}
                            </span>
                          );
                        })}
                      </span>
                    </div>
                  ))}
                  <div className="mkt-stack-axis">
                    <span />
                    <span className="ticks">
                      {[0, 20, 40, 60, 80, 100].map((t) => <span key={t}>{t}%</span>)}
                    </span>
                  </div>
                </div>
              ) : (
                <p className="mkt-empty">当前筛选条件下暂无市场结构数据。</p>
              )}
            </section>

            {/* 产品容量段：市场类型（细分）× 容量段 分组表 */}
            <section className="mkt-section" data-testid="market-products">
              <div className="mkt-sec-head">
                <span className="mkt-sec-icon"><FundOutlined /></span>
                <h3 className="mkt-sec-title">产品容量段</h3>
                <p className="mkt-sec-sub">按细分市场 × 容量段</p>
                <span className="mkt-sec-note">{products.length} 款</span>
              </div>
              {capacityRows.length > 0 ? (
                <div className="mkt-sec-body">
                  <table className="mkt-cap-table">
                  <thead>
                    <tr>
                      <th>市场类型</th>
                      <th>容量段</th>
                      <th className="num">新增装机 (GWh)</th>
                      <th className="num">占比</th>
                      <th className="num">同比增长</th>
                    </tr>
                  </thead>
                  <tbody>
                    {capacityRows.map((r) => (
                      <tr key={r.key}>
                        {r.isHead && (
                          <td className="mkt-cap-seg" rowSpan={r.span}>{r.segment}</td>
                        )}
                        <td className="mkt-cap-band">
                          {r.band && <span className="mkt-cap-band-val">{r.band}</span>}
                          {r.sub && <span className="mkt-cap-band-sub">{r.sub}</span>}
                        </td>
                        {r.isHead && (
                          <>
                            <td className="num mkt-cap-num" rowSpan={r.span}>
                              {r.mwh != null ? gwh(r.mwh) : '—'}
                            </td>
                            <td className="num mkt-cap-share" rowSpan={r.span}>
                              {r.sharePct != null ? `${r.sharePct}%` : '—'}
                            </td>
                            <td className="num mkt-cap-yoy" rowSpan={r.span}>
                              {r.yoy != null ? `+${r.yoy}%` : '—'}
                            </td>
                          </>
                        )}
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              ) : (
                <p className="mkt-empty">暂无产品容量段数据。</p>
              )}
            </section>

            {/* 全球储能新增装机趋势（年度） */}
            <section className="mkt-section" data-testid="market-trend">
              <div className="mkt-sec-head">
                <span className="mkt-sec-icon"><LineChartOutlined /></span>
                <h3 className="mkt-sec-title">全球储能新增装机趋势</h3>
                <p className="mkt-sec-sub">
                  {installedTrend.length > 0 ? '年度新增装机与同比增长（浅色为预测基线）' : '年度新增装机与同/环比增长'}
                </p>
              </div>
              {yearlyTrend.length > 0 ? (
                <div className="mkt-sec-body">
                  <LazyChart option={trendOption} height={300} />
                </div>
              ) : (
                <p className="mkt-empty">当前筛选条件下暂无趋势数据。</p>
              )}
            </section>
          </div>

          {/* 市场观察（要点式，句首加粗） */}
          <section className="mkt-section" data-testid="market-observations">
            <div className="mkt-sec-head">
              <span className="mkt-sec-icon"><PieChartOutlined /></span>
              <h3 className="mkt-sec-title">市场观察</h3>
              <p className="mkt-sec-sub">基于{rangeText}信源事件的每日分析与洞察</p>
              <span className="mkt-sec-note">{empty ? '' : `${observations.length} 条`}</span>
            </div>
            {/* AI 研判非空时以 AI 卡为主；为空回退既有静态洞察，不展示 AI 卡 */}
            {analysis ? (
              <AiInsightCard insight={analysis} />
            ) : insights.length > 0 || observations.length > 0 ? (
              <ul className="mkt-bullets">
                {insights.map((text, i) => (
                  <li key={`ins-${i}`}><Inline text={text} /></li>
                ))}
                {observations.map((o: MarketObservation, i) => (
                  <li key={`obs-${i}`}>
                    {o.title && <strong>{o.title}</strong>}
                    {o.title && o.summary ? '：' : ''}
                    {o.summary && <Inline text={o.summary} />}
                    {o.judgment && <> 研判：{o.judgment}。</>}
                  </li>
                ))}
              </ul>
            ) : (
              <p className="mkt-empty">暂无市场观察，每日情报批次后自动更新。</p>
            )}
          </section>

          {/* 市场规模预测（顶层 forecast 非空时展示） */}
          {forecast && <ForecastCard forecast={forecast} />}
        </>
      )}
    </div>
  );
}
