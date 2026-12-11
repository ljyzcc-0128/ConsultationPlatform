import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Select, Spin, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  AppstoreOutlined,
  ArrowUpOutlined,
  ArrowDownOutlined,
  BarChartOutlined,
  FileTextOutlined,
  GlobalOutlined,
  LineChartOutlined,
  RobotOutlined,
  RocketOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import { LazyChart } from '../../components/LazyChart';
import { EmptyState } from '../../components/EmptyState';
import { getErrorMessage } from '../../api/client';
import { importanceMeta } from '../../constants/insight';
import {
  fetchAnalysisHomeOverview,
  type HomeOverview,
  type PricePoint,
  type ProjectItem,
} from '../../api/analysisHome';
import { fetchMaterials, type IndicatorSeries } from '../../api/supplyChain';

/**
 * 分析中心·首页（挂载在 /analysis，对齐设计稿"全球储能产业态势总览"）。
 * 布局：
 * 1. 页头一行：图标+标题+副标题 | 数据更新时间
 * 2. KPI ×5（横卡：图标在左，标签/大数值/涨幅在右；全部为每日信源真实统计）
 * 3. 产业态势研判（AI）整行横条：左标题 | 研判文本 | 查看完整研判→
 * 4. 左 8fr 供应链动态·碳酸锂价格与机构预测（品类/时间筛选+最新均价竖排+图表）| 右 4fr 堆叠：
 *    政策与合规·关键变化（类型胶囊+标题+日期）、行业与竞品·核心竞对异动（logo+类型胶囊+摘要）
 * 5. 左 7fr 机构预测表现（观点/正错/准确率进度条）| 右 5fr AI 观点与影响（浅绿卡 bullet）
 * 6. 左 7fr 市场规模与趋势·关键增长信号（类别+大字+涨幅+sparkline）| 右 5fr 项目与机会·最新重点机会表
 */

/** 增长信号卡：code → 类别 + 大字名称（对齐设计稿三卡） */
const GROWTH_META: Record<string, { category: string; title: string }> = {
  'growth-mena': { category: '重点增长区域', title: '中东非' },
  'growth-aidc': { category: '高增长场景', title: 'AIDC（数据中心）' },
  'growth-cube': { category: '产品容量趋势', title: '6.25MWh+' },
};

/** 国旗 emoji（项目表 国家/地区 列） */
const FLAGS: Record<string, string> = {
  沙特: '🇸🇦', 英国: '🇬🇧', 美国: '🇺🇸', 中国: '🇨🇳', 德国: '🇩🇪',
  澳大利亚: '🇦🇺', 智利: '🇨🇱', 南非: '🇿🇦', 土耳其: '🇹🇷', 印度: '🇮🇳',
  菲律宾: '🇵🇭', 巴西: '🇧🇷',
};

/** 项目阶段 → 胶囊色 */
const STAGE_COLOR: Record<string, string> = {
  规划中: '#64748b', 前期筹备: '#64748b', 即将招标: '#d97706',
  招标中: '#2563eb', 已中标: '#16a34a', 在建: '#ea580c', 已投运: '#15803d',
};

/** 竞对 logo 底色（按公司名稳定取色） */
const LOGO_COLORS = ['#111827', '#dc2626', '#2563eb', '#0d9488', '#d97706', '#7c5cd6'];

/** 机构预测虚线配色（绿/蓝/黄，对齐设计稿机构 A/B/C） */
const ORG_COLORS = ['#16a34a', '#2563eb', '#d97706'];

/** 态势方向词 → 标签样式（横条右上角方向标签） */
const TREND_TAGS: { match: RegExp; label: string; color: string; bg: string }[] = [
  { match: /机会扩大|机会增加|需求旺盛|加速增长/, label: '机会扩大', color: '#15803d', bg: 'rgba(22,163,74,.12)' },
  { match: /短期承压|承压|放缓|回落|走弱/, label: '短期承压', color: '#c2410c', bg: 'rgba(234,88,12,.12)' },
  { match: /风险聚集|风险上行|风险加剧/, label: '风险聚集', color: '#b91c1c', bg: 'rgba(220,38,38,.12)' },
  { match: /转折信号|拐点|转向/, label: '转折信号', color: '#1d4ed8', bg: 'rgba(37,99,235,.12)' },
  { match: /平稳|稳中有进|稳中向好|总体稳定/, label: '态势平稳', color: '#475569', bg: 'rgba(100,116,139,.12)' },
];

/** 从态势判断文本提取方向词渲染彩色标签（未命中词表时取首句前 6 字，灰色兜底） */
function OutlookTrendTag({ judgment }: { judgment: string }) {
  const hit = TREND_TAGS.find((t) => t.match.test(judgment));
  const text = hit ? hit.label : judgment.split(/[。，,]/)[0].slice(0, 6);
  const color = hit?.color ?? '#475569';
  const bg = hit?.bg ?? 'rgba(100,116,139,.12)';
  return (
    <span style={{ padding: '4px 12px', borderRadius: 999, background: bg, color,
      fontSize: 13, fontWeight: 600, whiteSpace: 'nowrap' }}>{text}</span>
  );
}

/** 竞对品牌字标（对齐设计稿 CATL/SUNGROW/BYD logo 风格；未匹配回退首字色块） */
const LOGO_META: Record<string, { text: string; bg: string; color: string; radius: string; italic?: boolean; border?: string }> = {
  宁德时代: { text: 'CATL', bg: '#111827', color: '#fff', radius: '6px' },
  阳光电源: { text: 'SUNGROW', bg: '#fff', color: '#1341a4', radius: '6px', italic: true, border: '1px solid #c9d7f5' },
  比亚迪: { text: 'BYD', bg: '#c8102e', color: '#fff', radius: '999px', italic: true },
};

/** 预测机构排序：后端按机构名字典序分组取色，绿=SMM（最乐观）/ 蓝=中信证券 / 橙=高工研 */

/** 价格类指标：剔除供给类（与原材料市场子页口径一致） */
const isWarehouseIndicator = (i: IndicatorSeries) => /仓单/.test(`${i.code} ${i.name}`);
const isSupplyIndicator = (i: IndicatorSeries) =>
  /排产|产量|开工率|产能|供给|需求|进口/.test(`${i.code} ${i.name}`);

/** 机构预测表现中不展示的机构（对外口径统一后保留历史快照，前端隐藏） */
const HIDDEN_ORGS = new Set(['广期所']);

/** 价格数值展示：<1 保留 3 位小数，其余 2 位 */
function fmtPrice(v: number): string {
  return Math.abs(v) < 1 ? v.toFixed(3) : v.toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}

/** 环比（%）：末点相对 lookbackDays 天前最近一点（前端按所选序列现算，口径与后端一致） */
function pctFrom(points: PricePoint[], lookbackDays: number): number | null {
  if (points.length < 2) return null;
  const last = points[points.length - 1];
  if (last.value == null) return null;
  const threshold = Date.parse(last.date) - lookbackDays * 86400000;
  let base: number | null = null;
  for (let i = points.length - 2; i >= 0; i--) {
    if (Date.parse(points[i].date) <= threshold && points[i].value != null) {
      base = points[i].value;
      break;
    }
  }
  if (base == null || base === 0) return null;
  return Math.round((last.value - base) / base * 1000) / 10;
}

/** 环比涨跌：带符号箭头，正绿负红 */
function PctText({ value }: { value: number | null | undefined }) {
  if (value == null) return <span className="cp-kpi-trend is-flat">-</span>;
  const up = value >= 0;
  return (
    <span className={`cp-kpi-trend ${up ? 'is-up' : 'is-down'}`}>
      {up ? <ArrowUpOutlined /> : <ArrowDownOutlined />}
      {up ? '+' : ''}{value.toFixed(1)}%
    </span>
  );
}

/** KPI 横卡（图标在左，标签/数值/涨幅在右） */
function KpiCard({
  icon,
  label,
  value,
  unit,
  trend,
  windowTag,
}: {
  icon: React.ReactNode;
  label: string;
  value: string;
  unit: string;
  trend?: number | null;
  windowTag?: string;
}) {
  return (
    <div className="cp-kpi">
      <span className="cp-kpi-icon">{icon}</span>
      <div className="cp-kpi-body">
        <p className="cp-kpi-label">{label}</p>
        <p className="cp-kpi-value">
          {value}
          <small> {unit}</small>
          {windowTag && <span className="cp-kpi-window">{windowTag}</span>}
          {trend != null && <PctText value={trend} />}
        </p>
      </div>
    </div>
  );
}

export function AnalysisHomePage() {
  const navigate = useNavigate();
  const [data, setData] = useState<HomeOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  /** 原材料市场指标（与供应链模块同一数据源） */
  const [materials, setMaterials] = useState<IndicatorSeries[] | null>(null);
  /** 锂价图时间窗口（视觉筛选，默认近90天对齐设计稿） */
  const [priceRange, setPriceRange] = useState('近90天');
  /** 当前选中品类（默认电池级碳酸锂） */
  const [materialCode, setMaterialCode] = useState('lic-lc');

  useEffect(() => {
    let cancelled = false;
    fetchAnalysisHomeOverview()
      .then((d) => { if (!cancelled) setData(d); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); });
    // 品类下拉与图表数据来自原材料市场接口；失败时回退总览锂价序列
    fetchMaterials()
      .then((d) => { if (!cancelled) setMaterials(d.indicators); })
      .catch(() => { if (!cancelled) setMaterials(null); });
    return () => { cancelled = true; };
  }, []);

  /** 所选品类序列：数据来自原材料市场接口；接口缺失时回退总览锂价历史 */
  const selected: IndicatorSeries | null = useMemo(() => {
    if (!data) return null;
    const fallback: IndicatorSeries = {
      code: 'lic-lc',
      name: '电池级碳酸锂（99.5%）',
      unit: data.lithium.unit,
      dataScope: 'EXTERNAL_MARKET_DATA',
      sourceName: 'SMM',
      latestValue: data.lithium.history[data.lithium.history.length - 1]?.value ?? null,
      momChange: null,
      points: data.lithium.history,
      subjects: [],
      subjectTrend: [],
    };
    const prices = (materials ?? []).filter(
      (i) => i.dataScope === 'EXTERNAL_MARKET_DATA'
        && !isWarehouseIndicator(i) && !isSupplyIndicator(i));
    return prices.find((i) => i.code === materialCode) ?? prices[0] ?? fallback;
  }, [data, materials, materialCode]);

  /** 价格图数据：横轴 = 窗口内历史 ∪ 预测日期；区间阴影 = 多机构 min/max 堆叠带（仅碳酸锂） */
  const lithiumChart = useMemo(() => {
    const points = selected?.points ?? [];

    // 时间窗口过滤（近30天/近90天/近一年/近三年）
    const windowDays: Record<string, number> = { 近30天: 30, 近90天: 90, 近一年: 365, 近三年: 1095 };
    const last = points.length > 0 ? points[points.length - 1] : null;
    const lastDate = last?.date ?? null;
    const from = lastDate
      ? new Date(Date.parse(lastDate) - (windowDays[priceRange] ?? 90) * 86400000)
          .toISOString().slice(0, 10)
      : null;
    const shown = points.filter((p) => p.value != null && (!from || p.date >= from));

    // 预测机构排序：与"机构预测表现"表一致，取色 绿/蓝/黄
    const accOrder = (data?.forecastAccuracy ?? [])
      .filter((r) => !HIDDEN_ORGS.has(r.orgName))
      .map((r) => r.orgName);
    const allForecasts = (selected?.code === 'lic-lc' ? data?.lithium.forecasts ?? [] : [])
      .filter((f) => !HIDDEN_ORGS.has(f.org))
      .sort((a, b) => {
        const ia = accOrder.indexOf(a.org);
        const ib = accOrder.indexOf(b.org);
        return (ia === -1 ? 99 : ia) - (ib === -1 ? 99 : ib);
      });
    // 预测区截短：长度随窗口联动（近30天→预测30天；更大窗口→75天封顶，对齐样例构图）
    const forecastDays = Math.min(75, windowDays[priceRange] ?? 90);
    const cutoff = lastDate
      ? new Date(Date.parse(lastDate) + forecastDays * 86400000).toISOString().slice(0, 10)
      : null;
    const forecasts = allForecasts
      .map((f) => ({ org: f.org, points: f.points.filter((p) => !cutoff || p.date <= cutoff) }))
      .filter((f) => f.points.length > 0);

    const dateSet = new Set<string>(shown.map((p) => p.date));
    forecasts.forEach((f) => f.points.forEach((p) => dateSet.add(p.date)));
    const dates = [...dateSet].sort();

    const historyMap = new Map(shown.map((p) => [p.date, p.value as number]));
    const byDate = new Map<string, number[]>();
    forecasts.forEach((f) =>
      f.points.forEach((p) =>
        byDate.set(p.date, [...(byDate.get(p.date) ?? []), p.value])));
    const bandLow = dates.map((d) => {
      const vals = byDate.get(d);
      return vals ? Math.min(...vals) : null;
    });
    const bandRange = dates.map((d) => {
      const vals = byDate.get(d);
      return vals ? Math.max(...vals) - Math.min(...vals) : null;
    });

    // 机构虚线从"当前"历史末点连出（首点补历史末值）
    const lastValue = lastDate ? historyMap.get(lastDate) ?? null : null;
    const seriesOf = (pts: PricePoint[]) =>
      dates.map((d) => {
        if (d === lastDate) return lastValue;
        return pts.find((p) => p.date === d)?.value ?? null;
      });

    return {
      dates,
      historyVals: dates.map((d) => historyMap.get(d) ?? null),
      bandLow,
      bandRange,
      seriesOf,
      lastDate,
      hasForecasts: forecasts.length > 0,
      // 图例名：真实机构（与预测表现表顺序一致）
      forecastLabels: forecasts.map((f) => f.org),
    };
  }, [selected, data, priceRange]);

  if (error) {
    return <EmptyState title="首页数据加载失败" description={error} />;
  }
  if (!data) {
    return (
      <div className="cp-loading">
        <Spin />
      </div>
    );
  }

  const { kpis, outlook, lithium } = data;
  const isLithium = selected?.code === 'lic-lc';

  /** 机构预测表现：隐藏不展示的机构后渲染 */
  const visibleAccuracy = data.forecastAccuracy.filter((r) => !HIDDEN_ORGS.has(r.orgName));

  /** 品类下拉选项：原材料市场价格类指标（label 带来源平台）；接口缺失时兜底碳酸锂 */
  const priceMaterials = (materials ?? []).filter((i) => !isWarehouseIndicator(i) && !isSupplyIndicator(i));
  const categoryOptions = priceMaterials.length > 0
    ? priceMaterials.map((i) => ({ value: i.code, label: `${i.name} · ${i.sourceName ?? ''}` }))
    : [{ value: 'lic-lc', label: '电池级碳酸锂（99.5%） · SMM' }];

  /** 左侧价格栏：所选序列最新价 + 周/月环比（前端现算，口径与后端一致） */
  const selPoints = selected?.points ?? [];
  const selLatest = selPoints.length > 0 ? selPoints[selPoints.length - 1].value : null;
  const selWow = pctFrom(selPoints, 7);
  const selMom = pctFrom(selPoints, 30);

  /** 价格图配置：实际价格实线 + 当前分隔线 + 机构预测区间阴影 + 机构虚线（对齐设计稿） */
  const lithiumOption = {
    tooltip: {
      trigger: 'axis' as const,
      formatter: (params: { name: string; marker: string; seriesName: string; value: number | null }[]) => {
        const rows = params.filter((p) => !p.seriesName.startsWith('_'));
        return [`<b>${params[0]?.name ?? ''}</b>`,
          ...rows.map((p) =>
            `${p.marker}${p.seriesName}：${p.value == null ? '-' : fmtPrice(p.value)} ${selected?.unit ?? ''}`),
        ].join('<br/>');
      },
    },
    legend: {
      bottom: 0,
      textStyle: { fontSize: 11 },
      itemWidth: 18,
      // 显式列出可见系列：机构A/B/C预测（虚线）+ "预测区间"（阴影带的堆叠辅助系列不进图例）
      data: isLithium
        ? ['实际价格',
           ...lithiumChart.forecastLabels,
           { name: '预测区间', icon: 'roundRect', itemStyle: { color: 'rgba(22, 163, 74, 0.28)' } }]
        : ['实际价格'],
    },
    // 右侧留白容纳"机构预测区间"端标签
    grid: { left: 44, right: isLithium ? 76 : 18, top: 20, bottom: 46 },
    xAxis: {
      type: 'category' as const,
      data: lithiumChart.dates,
      axisLabel: {
        fontSize: 10.5,
        interval: Math.max(Math.floor(lithiumChart.dates.length / 7) - 1, 0),
      },
      boundaryGap: false,
    },
    yAxis: {
      type: 'value' as const,
      scale: true,
      name: `价格（${selected?.unit ?? ''}）`,
      nameTextStyle: { fontSize: 10.5, color: '#8a97ad', align: 'left' as const },
      nameGap: 12,
      axisLabel: { fontSize: 10.5 },
      // 碳酸锂固定 7-10 万元/吨刻度（对齐设计稿）
      ...(isLithium ? { min: 7, max: 10 } : {}),
    },
    series: [
      {
        name: '实际价格',
        type: 'line',
        data: lithiumChart.historyVals,
        showSymbol: false,
        lineStyle: { width: 2, color: '#166534' },
        itemStyle: { color: '#166534' },
        connectNulls: false,
        markLine: lithiumChart.lastDate
          ? {
              symbol: 'none',
              silent: true,
              lineStyle: { type: 'dashed' as const, color: '#94a3b8' },
              label: { formatter: '当前', fontSize: 10.5, color: '#64748b', position: 'end' as const },
              data: [{ xAxis: lithiumChart.lastDate }],
            }
          : undefined,
      },
      ...(isLithium ? [{
        name: '_bandLow',
        type: 'line',
        stack: 'band',
        data: lithiumChart.bandLow,
        symbol: 'none',
        lineStyle: { opacity: 0 },
        silent: true,
        tooltip: { show: false },
      }, {
        name: '_bandRange',
        type: 'line',
        stack: 'band',
        data: lithiumChart.bandRange,
        symbol: 'none',
        lineStyle: { opacity: 0 },
        areaStyle: { color: 'rgba(22, 163, 74, 0.14)' },
        silent: true,
        tooltip: { show: false },
        // 阴影带末端标注"机构预测区间"（对齐设计稿）
        endLabel: lithiumChart.hasForecasts
          ? { show: true, formatter: '机构预测区间', color: '#16a34a', fontSize: 10, distance: 6 }
          : undefined,
      }] : []),
      ...lithiumChart.forecastLabels.map((label, i) => {
        const f = lithium.forecasts.find((x) => x.org === label)!;
        return {
          name: label,
          type: 'line' as const,
          data: lithiumChart.seriesOf(f.points),
          showSymbol: false,
          lineStyle: { type: 'dashed' as const, width: 1.6, color: ORG_COLORS[i % ORG_COLORS.length] },
          itemStyle: { color: ORG_COLORS[i % ORG_COLORS.length] },
        };
      }),
    ],
  };

  /** 重点机会表列（对齐设计稿：项目/国家/场景/容器规模/阶段/关注度） */
  const projectColumns: ColumnsType<ProjectItem> = [
    {
      title: '项目名称',
      dataIndex: 'projectName',
      ellipsis: true,
      render: (v) => <b className="cp-cell-strong">{v}</b>,
    },
    {
      title: '国家/地区',
      dataIndex: 'country',
      width: 100,
      render: (v: string | null) => (v ? <span className="cp-flag">{FLAGS[v] ?? ''} {v}</span> : '-'),
    },
    { title: '应用场景', dataIndex: 'scenario', width: 88 },
    {
      title: '容器规模',
      dataIndex: 'capacityMwh',
      width: 92,
      render: (v: number | null) => (v == null ? '-' : `${v.toLocaleString()} MWh`),
    },
    {
      title: '项目阶段',
      dataIndex: 'stage',
      width: 92,
      render: (v: string | null) =>
        v ? <span className="cp-pill" style={{ color: STAGE_COLOR[v] ?? '#64748b' }}>{v}</span> : '-',
    },
    {
      title: '关注度',
      dataIndex: 'attention',
      width: 72,
      render: (v: number) => (
        <span className={`cp-pill ${v >= 600 ? 'is-high' : v >= 300 ? 'is-mid' : 'is-low'}`}>
          {v >= 600 ? '高' : v >= 300 ? '中' : '低'}
        </span>
      ),
    },
  ];

  return (
    <div className="cp-page cp-home" data-testid="home-page">
      {/* 页头一行：图标 + 标题 + 副标题 | 数据更新时间 */}
      <div className="cp-home-head">
        <span className="cp-title-icon"><GlobalOutlined /></span>
        <h2>全球储能产业态势总览</h2>
        <p className="cp-sub">聚合政策、市场、竞争、项目与供应链的产业情报与趋势研判</p>
        <span className="cp-flex" />
        <span className="cp-updated-at">数据更新：{data.generatedAt}</span>
      </div>

      {/* KPI 行 ×5 */}
      <div className="cp-kpis" data-testid="home-kpis">
        <KpiCard
          icon={<BarChartOutlined />}
          label="全球储能市场规模（2026E）"
          value={kpis.marketSize.value == null ? '-' : kpis.marketSize.value.toLocaleString()}
          unit={kpis.marketSize.unit}
          trend={kpis.marketSize.yoyPct}
        />
        <KpiCard
          icon={<AppstoreOutlined />}
          label="已落地项目机会"
          value={kpis.projects.count.toLocaleString()}
          unit="个"
          trend={kpis.projects.yoyPct}
        />
        <KpiCard
          icon={<TeamOutlined />}
          label="重点关注竞对动态"
          value={String(kpis.competitorEvents.count)}
          unit="条"
          windowTag="近30天"
        />
        <KpiCard
          icon={<FileTextOutlined />}
          label="重要政策更新"
          value={String(kpis.policyUpdates.count)}
          unit="项"
          windowTag="近30天"
        />
        <KpiCard
          icon={<LineChartOutlined />}
          label="碳酸锂现货均价"
          value={kpis.lithiumPrice.value == null ? '-' : Math.round(kpis.lithiumPrice.value * 10000).toLocaleString()}
          unit="元/吨"
          trend={kpis.lithiumPrice.wowPct}
        />
      </div>

      {/* 产业态势研判（AI）整行横条 */}
      <section className="cp-outlook-bar" data-testid="home-outlook">
        <div className="cp-outlook-head">
          <span className="cp-section-icon"><RobotOutlined /></span>
          <h3>产业态势研判（AI）</h3>
          <p className="cp-sub">基于新闻数据、市场、价格、项目与供应链信息的综合分析</p>
          <span className="cp-flex" />
          {outlook?.judgment && <OutlookTrendTag judgment={outlook.judgment} />}
        </div>
        <p className="cp-outlook-text">
          {outlook ? outlook.summary : '暂无 AI 产业态势研判（每日情报批次生成后展示）。'}
        </p>
        <button type="button" className="cp-btn-outline" onClick={() => navigate('/analysis/daily-brief')}>
          查看完整研判 →
        </button>
      </section>

      {/* 供应链动态（左大卡） | 右列：政策关键变化 + 核心竞对异动 */}
      <div className="cp-home-row4">
        <section className="cp-section cp-home-wide" data-testid="home-supply-chain">
          <div className="cp-section-head">
            <span className="cp-section-icon"><LineChartOutlined /></span>
            <h3>供应链动态 · 碳酸锂价格与机构预测</h3>
            <span className="cp-flex" />
            <button type="button" className="cp-link" onClick={() => navigate('/supply-chain/board')}>
              更多物料 →
            </button>
          </div>
          <div className="cp-lithium-grid">
            {selected && selected.points.length > 0 ? (
              <>
                {/* 左侧：品类筛选 + 最新均价竖排（品类数据来自原材料市场） */}
                <div className="cp-price-side">
                  <Select
                    size="small"
                    style={{ width: '100%' }}
                    value={selected.code}
                    onChange={(v) => setMaterialCode(String(v))}
                    options={categoryOptions}
                  />
                  <p className="cp-price-source">数据来源：SMM / 卓创资讯</p>
                  <p className="cp-price-side-label">最新现货均价</p>
                  <p className="cp-price-now">
                    {selLatest == null ? '-'
                      : isLithium ? Math.round(selLatest * 10000).toLocaleString() : fmtPrice(selLatest)}
                    <small> {isLithium ? '元/吨' : selected.unit}</small>
                  </p>
                  <p className="cp-price-chg">
                    <span>周环比</span>
                    <PctText value={selWow} />
                  </p>
                  <p className="cp-price-chg">
                    <span>月环比</span>
                    <PctText value={selMom} />
                  </p>
                </div>
                {/* 右侧：时间筛选横排（对齐样例）+ 大图 */}
                <div className="cp-chart-col">
                  <div className="cp-range-btns">
                    {['近30天', '近90天', '近一年', '近三年'].map((r) => (
                      <button
                        key={r}
                        type="button"
                        className={r === priceRange ? 'is-active' : ''}
                        onClick={() => setPriceRange(r)}
                      >
                        {r}
                      </button>
                    ))}
                  </div>
                  <div className="cp-panel">
                    <LazyChart height={220} option={lithiumOption} />
                  </div>
                </div>
              </>
            ) : (
              <p className="cp-empty-note">暂无原材料市场价格数据。</p>
            )}
          </div>

          {/* 机构预测表现（卡内子块） */}
          <div className="cp-acc-block" data-testid="home-forecast-accuracy">
            <div className="cp-acc-title-row">
              <h4>机构预测表现</h4>
              <p className="cp-sub">近 12 个月，30 日价格涨跌方向预测</p>
            </div>
            <div className="cp-acc-table">
              <div className="cp-acc-head">
                <span>机构</span><span>最新观点（未来30日）</span><span>正确 / 错误</span><span>历史准确率 ⓘ</span>
              </div>
              {visibleAccuracy.map((r, i) => (
                <div key={r.orgName} className="cp-acc-row" data-testid="forecast-accuracy-row">
                  <span className="cp-cell-strong">
                    <span className="cp-acc-medal">{['🥇', '🥈', '🥉'][i] ?? ''}</span>
                    {r.orgName}
                  </span>
                  <span>
                    <span className={`cp-stance ${r.stance === '看涨' ? 'is-bull' : 'is-bear'}`}>{r.stance}</span>
                  </span>
                  <span>{r.correctCount} / {r.wrongCount}</span>
                  <span className="cp-acc-cell">
                    <span className="cp-acc-bar">
                      <i style={{ width: `${r.accuracyPct ?? 0}%` }} />
                    </span>
                    <b>{r.accuracyPct == null ? '-' : `${r.accuracyPct.toFixed(1)}%`}</b>
                  </span>
                </div>
              ))}
              {visibleAccuracy.length === 0 && (
                <p className="cp-empty-note">暂无机构预测表现数据。</p>
              )}
            </div>
          </div>
        </section>

        <div className="cp-home-col">
          <section className="cp-section" data-testid="home-policy">
            <div className="cp-section-head">
              <span className="cp-section-icon"><FileTextOutlined /></span>
              <h3>政策与合规 · 关键变化</h3>
              <span className="cp-flex" />
              <button type="button" className="cp-link" onClick={() => navigate('/analysis/policy')}>
                进入专题 →
              </button>
            </div>
            {data.policyChanges.length > 0 ? (
              <ul className="cp-policy-list">
                {data.policyChanges.map((item) => {
                  const p1 = item.importance === 'P1';
                  const imp = importanceMeta(item.importance);
                  return (
                    <li key={item.insightId} className="cp-policy-row">
                      <span
                        className={`cp-policy-tag ${p1 ? 'is-key' : 'is-req'}`}
                        style={p1 ? undefined : { color: imp.color, background: `${imp.color}1a` }}
                      >
                        {p1 ? '重点变化' : '要求强化'}
                      </span>
                      <span className="cp-policy-body">
                        <span className="cp-view-title">{item.title}</span>
                        {item.summary && <span className="cp-policy-desc">{item.summary}</span>}
                        <span className="cp-policy-date">{item.eventDate ?? '-'}</span>
                      </span>
                    </li>
                  );
                })}
              </ul>
            ) : (
              <p className="cp-empty-note">暂无政策关键变化情报。</p>
            )}
          </section>

          <section className="cp-section" data-testid="home-competitor">
            <div className="cp-section-head">
              <span className="cp-section-icon"><TeamOutlined /></span>
              <h3>行业与竞品 · 核心竞对异动</h3>
              <span className="cp-flex" />
              <button type="button" className="cp-link" onClick={() => navigate('/analysis/industry')}>
                进入专题 →
              </button>
            </div>
            {data.competitorMoves.length > 0 ? (
              <ul className="cp-move-list">
                {data.competitorMoves.map((m, i) => {
                  const logo = LOGO_META[m.companyName];
                  return (
                    <li key={m.id} className="cp-move-row">
                      <span
                        className="cp-move-logo"
                        style={logo
                          ? {
                              background: logo.bg,
                              color: logo.color,
                              borderRadius: logo.radius,
                              fontStyle: logo.italic ? 'italic' : 'normal',
                              fontSize: logo.text.length > 4 ? 8 : 11,
                              border: logo.border,
                            }
                          : { background: LOGO_COLORS[i % LOGO_COLORS.length] }}
                      >
                        {logo ? logo.text : m.companyName.slice(0, 1)}
                      </span>
                      <span className="cp-move-name">{m.companyName}</span>
                      <span className="cp-type-tag">{m.eventType}</span>
                      <p className="cp-move-desc">{m.summary ?? m.title}</p>
                    </li>
                  );
                })}
              </ul>
            ) : (
              <p className="cp-empty-note">暂无 P1 级竞对异动。</p>
            )}
          </section>
        </div>
      </div>

      {/* 市场规模·关键增长信号 | 项目与机会·最新重点机会 */}
      <div className="cp-home-grid">
        <section className="cp-section" data-testid="home-growth">
          <div className="cp-section-head">
            <span className="cp-section-icon"><BarChartOutlined /></span>
            <h3>市场规模与趋势 · 关键增长信号</h3>
            <span className="cp-flex" />
            <button type="button" className="cp-link" onClick={() => navigate('/analysis/market')}>
              进入专题 →
            </button>
          </div>
          <div className="cp-spark-cards">
            {data.growthSignals.length === 0 && (
              <p className="cp-empty-note">暂无增长信号数据，待真实指标采集后更新。</p>
            )}
            {data.growthSignals.map((s) => {
              const meta = GROWTH_META[s.code] ?? { category: '增长信号', title: s.name };
              return (
                <div key={s.code} className="cp-spark-card">
                  <p className="cp-spark-cat">{meta.category}</p>
                  <p className="cp-spark-title">{meta.title}</p>
                  <p className="cp-spark-value">
                    {s.latestPct == null ? '-' : `+${s.latestPct.toFixed(1)}%`}
                  </p>
                  {s.points.length > 1 && (
                    <LazyChart
                      height={40}
                      option={{
                        grid: { left: 4, right: 4, top: 6, bottom: 4 },
                        xAxis: { type: 'category', data: s.points.map((p) => p.date), show: false, boundaryGap: false },
                        yAxis: { type: 'value', show: false, scale: true },
                        series: [{
                          name: s.name,
                          type: 'line',
                          data: s.points.map((p) => p.pct),
                          smooth: true,
                          showSymbol: false,
                          lineStyle: { width: 2, color: '#16a34a' },
                          areaStyle: {
                            color: {
                              type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
                              colorStops: [
                                { offset: 0, color: 'rgba(22, 163, 74, 0.28)' },
                                { offset: 1, color: 'rgba(22, 163, 74, 0.02)' },
                              ],
                            },
                          },
                        }],
                      }}
                    />
                  )}
                </div>
              );
            })}
          </div>
        </section>

        <section className="cp-section" data-testid="home-projects">
          <div className="cp-section-head">
            <span className="cp-section-icon"><RocketOutlined /></span>
            <h3>项目与机会 · 最新重点机会</h3>
            <span className="cp-flex" />
            <button type="button" className="cp-link" onClick={() => navigate('/analysis/project')}>
              进入专题 →
            </button>
          </div>
          <Table<ProjectItem>
            size="small"
            rowKey={(r) => `${r.projectName}-${r.eventDate ?? ''}`}
            columns={projectColumns}
            dataSource={data.projects}
            pagination={false}
          />
        </section>
      </div>
    </div>
  );
}
