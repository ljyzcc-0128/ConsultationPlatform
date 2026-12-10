import { useEffect, useMemo, useState } from 'react';
import { useParams } from 'react-router-dom';
import { Select, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { LazyChart } from '../../components/LazyChart';
import { EmptyState } from '../../components/EmptyState';
import {
  getModuleColors,
  getTrendColors,
  moduleChartPalette,
  type ChartPalette,
} from '../../theme/chartTheme';
import { useTheme } from '../../theme/ThemeProvider';
import { getErrorMessage } from '../../api/client';
import {
  fetchCommentary,
  fetchInventory,
  fetchMaterials,
  fetchSuppliers,
  fetchSupplierProfile,
  type MarketCommentary,
  type IndicatorSeries,
  type InventoryBlock,
  type SupplierListItem,
  type SupplierProfile,
  type FinTable,
} from '../../api/supplyChain';

/**
 * 供应链看板（合并版式）：单页自上而下
 * 页头（标题 + 时间切换 + 更新时间）
 * + KPI 卡（核心指标 / 监测品类 / 价格上行 / 30 日区间）
 * + 价格指数走势（基期=100）+ 涨跌分布环形图
 * + 核心品类监测明细表（分组筛选）
 * + 供需与库存：库存堆叠走势 / 环节占比 / 供给与平衡明细
 * SC-004 供应商档案：搜索选择供应商 → 单供应商完整档案
 */

/** 数值展示：小数值（如 0.34 元/Wh）保留 3 位小数，其余 2 位 */
function fmtValue(v: number): string {
  return Math.abs(v) < 1 ? v.toFixed(3) : v.toFixed(2);
}

/** 涨跌变化展示（%）：红涨绿跌，null/0 中性灰 */
function fmtChange(v: number | null | undefined): { text: string; cls: string } {
  if (v == null) return { text: '--', cls: 'flat' };
  if (Math.abs(v) < 0.05) return { text: '0.0%', cls: 'flat' };
  return { text: `${v > 0 ? '+' : ''}${v}%`, cls: v > 0 ? 'up' : 'down' };
}

const DAY_MS = 24 * 60 * 60 * 1000;

/** 日期字符串 → 毫秒时间戳（统一按解析结果比较，保证区间窗口口径一致） */
function dateMs(d: string): number {
  const t = new Date(d).getTime();
  return Number.isNaN(t) ? 0 : t;
}

function matchText(i: IndicatorSeries): string {
  return `${i.code} ${i.name}`;
}

/** 仓单类指标：不计入价格看板（价格走势 / 明细表过滤掉） */
function isWarehouseIndicator(i: IndicatorSeries): boolean {
  return /仓单/.test(matchText(i));
}

/** 供给类指标（排产 / 产量 / 开工率 / 产能 / 供需 / 进口）→ 渲染进供需与库存区块 */
function isSupplyIndicator(i: IndicatorSeries): boolean {
  return /排产|产量|开工率|产能|供给|需求|进口/.test(matchText(i));
}

/** 指标分组：优先用接口提供的 category，缺失时按名称关键词归类（真实后端 passthrough 兼容） */
function groupLabel(i: IndicatorSeries): string {
  if (i.category) return i.category;
  const t = matchText(i);
  if (/氮/.test(t)) return '工业气体';
  if (/锂|盐湖/.test(t)) return '锂电原料';
  if (/铜|铝/.test(t)) return '大宗金属';
  if (/板|钢|spa-h|q235/i.test(t)) return '钢材';
  return '其他指标';
}

const GROUP_ORDER = ['锂电原料', '大宗金属', '钢材', '工业气体', '其他指标'];

/** 更新频率：优先取接口 frequency 字段，缺失时按来源渠道推断 */
function frequencyOf(i: IndicatorSeries): string {
  if (i.frequency) return i.frequency;
  const s = i.sourceName || '';
  if (/卓创/.test(s)) return '每日早间价';
  if (/内部/.test(s)) return '内部数据';
  return '周度 / 月度';
}

function SectionSpin() {
  return (
    <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
      <Spin />
    </div>
  );
}

/* ---------------- 图表 option 构建 ---------------- */

function commonAxis(palette: ChartPalette) {
  return {
    axisLine: { lineStyle: { color: palette.line } },
    axisTick: { show: false },
    axisLabel: { color: palette.label, fontSize: 11 },
    splitLine: { lineStyle: { color: palette.line, type: 'dashed' as const } },
  };
}

/** 归一化到基期=100：截取锚点前 N 天窗口，窗口内首个数据点映射为 100 */
function normalizeIndexPoints(
  points: { date: string; value: number }[],
  anchorMs: number,
  days: number,
): [string, number][] {
  const start = anchorMs - (days - 1) * DAY_MS;
  const win = points
    .filter((p) => {
      const t = dateMs(p.date);
      return t >= start && t <= anchorMs;
    })
    .sort((a, b) => dateMs(a.date) - dateMs(b.date));
  if (win.length === 0) return [];
  const base = win[0].value;
  if (!base) return [];
  return win.map((p) => [p.date, Number(((p.value / base) * 100).toFixed(1))]);
}

/** 价格指数走势：选中品类（或全部）归一化到基期=100 的多线对比；
 * 条目可携带 color（与右侧品类列表色标一致），缺省按调色板顺序取色 */
function priceIndexOption(
  list: { name: string; points: { date: string; value: number }[]; color?: string }[],
  anchorMs: number,
  days: number,
  palette: ChartPalette,
) {
  const series = list
    .map((s, i) => {
      const data = normalizeIndexPoints(s.points, anchorMs, days);
      const color = s.color ?? palette.colors[i % palette.colors.length];
      return {
        name: s.name,
        type: 'line' as const,
        smooth: true,
        showSymbol: data.length === 1,
        emphasis: { focus: 'series' as const },
        lineStyle: { color, width: 2 },
        itemStyle: { color },
        data,
      };
    })
    .filter((s) => s.data.length >= 1);

  return {
    grid: { left: 44, right: 16, top: 18, bottom: 28 },
    tooltip: { trigger: 'axis', valueFormatter: (v: number) => Number(v).toFixed(1) },
    legend: { show: false },
    xAxis: {
      type: 'time',
      ...commonAxis(palette),
      splitLine: { show: false },
      axisLabel: {
        color: palette.label,
        fontSize: 11,
        formatter: (v: number) => {
          const d = new Date(v);
          return `${d.getMonth() + 1}/${d.getDate()}`;
        },
      },
    },
    yAxis: { type: 'value', scale: true, ...commonAxis(palette), axisLine: { show: false } },
    series,
  };
}

/** 分布环形图：品类数量或占比分布 */
function distPieOption(data: { name: string; value: number }[], palette: ChartPalette) {
  return {
    color: data.map((_, i) => palette.colors[i % palette.colors.length]),
    tooltip: { trigger: 'item', formatter: '{b}：{c}（{d}%）' },
    legend: {
      bottom: 0,
      icon: 'circle',
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: palette.label, fontSize: 11 },
    },
    series: [
      {
        type: 'pie',
        radius: ['52%', '74%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: palette.surface, borderWidth: 3 },
        label: { show: true, formatter: '{c}', fontWeight: 600, color: palette.label },
        data,
      },
    ],
  };
}

/**
 * 供需与库存组合图：
 * - 同 stack 组的柱状序列堆叠展示（库存环节细分），柱顶自动标注合计
 * - 无 stack 时保持传统"柱状 + 折线"组合（后端旧口径兼容）
 * - 不同单位自动双 Y 轴
 */
function inventoryOption(block: InventoryBlock, palette: ChartPalette) {
  const units: string[] = [];
  for (const s of block.series) {
    if (!units.includes(s.unit)) units.push(s.unit);
  }
  const stackKeys = [...new Set(block.series.filter((s) => s.stack).map((s) => s.stack!))];
  const hasStack = stackKeys.length > 0;

  const series: Record<string, unknown>[] = block.series.map((s, i) => ({
    name: s.name,
    type: s.type,
    data: s.data,
    yAxisIndex: Math.max(0, units.indexOf(s.unit)),
    smooth: s.type === 'line',
    barMaxWidth: hasStack ? 36 : 18,
    stack: s.stack ?? undefined,
    itemStyle: { color: palette.colors[i % palette.colors.length] },
    lineStyle: { color: palette.colors[i % palette.colors.length], width: 2 },
  }));

  // 堆叠合计：透明折线承载柱顶标签（不参与图例与 tooltip）
  if (hasStack) {
    const members = block.series.filter((s) => s.stack === stackKeys[0]);
    const totals = block.months.map((_, idx) =>
      members.reduce((sum, m) => sum + (m.data[idx] ?? 0), 0),
    );
    series.push({
      name: '合计',
      type: 'line',
      data: totals,
      symbolSize: 0,
      silent: true,
      lineStyle: { opacity: 0 },
      itemStyle: { opacity: 0 },
      tooltip: { show: false },
      label: {
        show: true,
        position: 'top',
        color: palette.label,
        fontSize: 11,
        fontWeight: 600,
        formatter: (p: { value: number }) =>
          p.value >= 1000 ? Math.round(p.value).toLocaleString() : fmtValue(p.value),
      },
    });
  }

  return {
    grid: { left: 56, right: units.length > 1 ? 56 : 24, top: 36, bottom: 40 },
    tooltip: { trigger: 'axis' },
    legend: {
      bottom: 0,
      itemWidth: 12,
      textStyle: { color: palette.label, fontSize: 11 },
      data: block.series.map((s) => s.name),
    },
    xAxis: {
      type: 'category',
      data: block.months,
      ...commonAxis(palette),
      splitLine: { show: false },
    },
    yAxis: units.map((unit, i) => ({
      type: 'value',
      name: unit,
      // 堆叠柱必须从 0 基线起画，否则总量视觉失真；非堆叠（旧口径）保持自适应
      scale: !hasStack,
      ...commonAxis(palette),
      axisLine: { show: false },
      splitLine: { show: i === 0 },
    })),
    series,
  };
}

/* ---------------- 通用小组件 ---------------- */

function ChangeChip({ value }: { value: number | null | undefined }) {
  const { text, cls } = fmtChange(value);
  return <span className={`ind-chip ${cls}`}>{text}</span>;
}

/** 区间数值展示：null → '--'，否则同 fmtValue 口径 */
function fmtStat(v: number | null | undefined): string {
  return v == null ? '--' : fmtValue(v);
}

/** 涨跌状态角标：上涨橙 / 下跌深绿 / 持平灰 */
function StatusChip({ change }: { change: number | null }): React.ReactElement {
  const { text, cls } = fmtChange(change);
  const label = cls === 'up' ? '上涨' : cls === 'down' ? '下跌' : '持平';
  return (
    <span className={`ind-chip ${cls}`}>
      {label}
      {cls !== 'flat' ? <em>{text}</em> : null}
    </span>
  );
}

/** 分组排序权重：GROUP_ORDER 之外的归类排到最后 */
function groupOrder(label: string): number {
  const idx = GROUP_ORDER.indexOf(label);
  return idx < 0 ? GROUP_ORDER.length : idx;
}

/** KPI 卡：标签 + 大数值 + 脚注，沿用全局主题令牌 */
function KpiCard({
  label,
  dot,
  value,
  unit,
  children,
}: {
  label: string;
  dot: string;
  value: React.ReactNode;
  unit?: string;
  children?: React.ReactNode;
}) {
  return (
    <div className="sc-kpi-card">
      <div className="sc-kpi-label">
        <span className="sc-kpi-dot" style={{ background: dot }} />
        {label}
      </div>
      <div className="sc-kpi-value">
        {value}
        {unit ? <small>{unit}</small> : null}
      </div>
      {children ? <div className="sc-kpi-foot">{children}</div> : null}
    </div>
  );
}

/** 全量指标中的最新数据日期（毫秒），作为区间窗口锚点 */
function latestDataMs(prices: IndicatorSeries[]): number {
  let max = 0;
  for (const i of prices) {
    for (const p of i.points) {
      const t = dateMs(p.date);
      if (t > max) max = t;
    }
  }
  return max;
}

/** 单指标区间统计：区间均价 / 最高 / 最低 / 最新报价与日期 / 区间环比（本窗口 vs 上一等长窗口） */
interface WinStat {
  avg: number | null;
  hi: number | null;
  lo: number | null;
  latest: number | null;
  latestDate: string | null;
  change: number | null;
}

function windowStat(points: IndicatorSeries['points'], anchorMs: number, days: number): WinStat {
  const curStart = anchorMs - (days - 1) * DAY_MS;
  const prevStart = anchorMs - (2 * days - 1) * DAY_MS;
  const prevEnd = anchorMs - days * DAY_MS;
  const cur: { value: number; date: string }[] = [];
  const prev: number[] = [];
  for (const p of points) {
    const t = dateMs(p.date);
    if (t >= curStart && t <= anchorMs) cur.push({ value: p.value, date: p.date });
    else if (t >= prevStart && t <= prevEnd) prev.push(p.value);
  }
  if (cur.length === 0) {
    return { avg: null, hi: null, lo: null, latest: null, latestDate: null, change: null };
  }
  const vals = cur.map((c) => c.value);
  const avg = vals.reduce((a, b) => a + b, 0) / vals.length;
  const last = cur.reduce((a, b) => (dateMs(b.date) >= dateMs(a.date) ? b : a));
  const prevAvg = prev.length ? prev.reduce((a, b) => a + b, 0) / prev.length : null;
  const change =
    prevAvg != null && prevAvg !== 0 ? Number((((avg - prevAvg) / prevAvg) * 100).toFixed(2)) : null;
  return {
    avg: Number(avg.toFixed(3)),
    hi: Math.max(...vals),
    lo: Math.min(...vals),
    latest: last.value,
    latestDate: last.date,
    change,
  };
}

/** 区间均价：窗口内各日价格之和 ÷ 窗口天数（周均价=7 天、月均价=30 天） */
function windowAvg(
  points: IndicatorSeries['points'],
  anchorMs: number,
  days: number,
): number | null {
  const start = anchorMs - (days - 1) * DAY_MS;
  const byDate = new Map<string, number>();
  for (const p of points) {
    const t = dateMs(p.date);
    if (t >= start && t <= anchorMs) byDate.set(p.date, p.value);
  }
  if (byDate.size === 0) return null;
  let sum = 0;
  for (const v of byDate.values()) sum += v;
  return Number((sum / days).toFixed(3));
}

/** 卓创氮气：多市场（地区+价格）口径，单独成卡，不进入指数走势折线图 */
function isNitrogen(i: IndicatorSeries): boolean {
  return /氮/.test(matchText(i));
}

/** 关键因素子标题（卓创原文以「标题：正文」分段），用于把 factors 拆成小标题展示 */
const FACTOR_LABELS = ['供应', '需求', '市场心态及其他'];

/** 将「供应：… 需求：… 市场心态及其他：…」拆成 [{ label, body }]；无法识别时返回空数组 */
function parseFactors(text: string): { label: string; body: string }[] {
  const hits: { label: string; idx: number }[] = [];
  for (const label of FACTOR_LABELS) {
    const idx = text.indexOf(`${label}：`);
    if (idx >= 0) hits.push({ label, idx });
  }
  if (hits.length === 0) return [];
  hits.sort((a, b) => a.idx - b.idx);
  return hits.map((h, k) => ({
    label: h.label,
    body: text.slice(h.idx + h.label.length + 1, k + 1 < hits.length ? hits[k + 1].idx : text.length).trim(),
  }));
}

/* ---------------- SC-001 原材料市场：合并版式（KPI + 走势/品类列表 + 明细表） ---------------- */

function MaterialsBoard({
  prices,
  anchorMs,
  selection,
  onSelect,
}: {
  prices: IndicatorSeries[];
  anchorMs: number;
  selection: string;
  onSelect: (code: string) => void;
}) {
  const { theme } = useTheme();
  const palette = moduleChartPalette(theme, 1);
  const [groupFilter, setGroupFilter] = useState('all');

  // 各品类当日统计（KPI / 品类列表 / 明细表均为当日快照）
  const statMap = useMemo(() => {
    const m = new Map<string, WinStat>();
    for (const i of prices) m.set(i.code, windowStat(i.points, anchorMs, 1));
    return m;
  }, [prices, anchorMs]);

  // 标签过滤后的品类（作用于右侧列表与明细表）
  const scopePrices = useMemo(
    () => (groupFilter === 'all' ? prices : prices.filter((i) => groupLabel(i) === groupFilter)),
    [prices, groupFilter],
  );

  // 氮气为「地区+价格」多市场主体，单独成卡；走势图与右侧品类列表剔除氮气
  const nitrogen = useMemo(() => prices.find(isNitrogen) ?? null, [prices]);
  const chartPrices = useMemo(() => scopePrices.filter((i) => !isNitrogen(i)), [scopePrices]);

  // 顶部卡片 tab：原材料品类（氮气以外的价格指数走势）/ 氮气（华东各地区价格）
  const [boardTab, setBoardTab] = useState<'materials' | 'nitrogen'>('materials');
  // 价格指数走势窗口：近 7 天 / 近 30 天（仅作用于走势图）
  const [chartDays, setChartDays] = useState(7);

  // 氮气点评（影响价格关键因素 + 趋势预判）：随所选日期回看，缺省最新一条
  const nitrogenCode = nitrogen?.code ?? null;
  // 可选交易日（倒序），默认选中最新一天
  const nDateOptions = useMemo(
    () => (nitrogen?.subjectTrend ?? []).map((d) => d.date).sort((a, b) => (a < b ? 1 : -1)),
    [nitrogen],
  );
  const [nDate, setNDate] = useState('');
  const nActiveDate = nDate && nDateOptions.includes(nDate) ? nDate : nDateOptions[0] ?? '';
  const [commentary, setCommentary] = useState<MarketCommentary | null>(null);
  useEffect(() => {
    if (!nitrogenCode) {
      setCommentary(null);
      return;
    }
    let cancelled = false;
    fetchCommentary(nitrogenCode, nActiveDate || undefined)
      .then((d) => { if (!cancelled) setCommentary(d); })
      .catch(() => { if (!cancelled) setCommentary(null); });
    return () => { cancelled = true; };
  }, [nitrogenCode, nActiveDate]);

  // 关键因素拆成「供应 / 需求 / 市场心态及其他」小标题
  const factorItems = useMemo(
    () => (commentary?.factors ? parseFactors(commentary.factors) : []),
    [commentary],
  );

  // 标签切换后选中品类若不在当前范围，回退到【全部】
  useEffect(() => {
    if (selection !== 'all' && !chartPrices.some((i) => i.code === selection)) onSelect('all');
  }, [chartPrices, selection, onSelect]);

  // 分组选项：GROUP_ORDER 排序，附带未归类分组
  const groupsPresent = useMemo(() => {
    const all = [...new Set(prices.map(groupLabel))];
    return all.sort((a, b) => groupOrder(a) - groupOrder(b));
  }, [prices]);

  // 核心指标卡：固定展示碳酸锂今日均价（按碳酸锂自身最新数据日计算，不随品类选中联动）
  const liStat = useMemo(() => {
    const ind = prices.find((i) => /碳酸锂/.test(matchText(i)));
    if (!ind || ind.points.length === 0) return null;
    let own = 0;
    for (const p of ind.points) {
      const t = dateMs(p.date);
      if (t > own) own = t;
    }
    return { ind, s: windowStat(ind.points, own, 1) };
  }, [prices]);

  // 品类配色：按当前范围内顺序稳定取色，品类列表色标与曲线颜色一一对应
  const colorMap = useMemo(() => {
    const m = new Map<string, string>();
    chartPrices.forEach((i, idx) => m.set(i.code, palette.colors[idx % palette.colors.length]));
    return m;
  }, [chartPrices, palette]);

  // 折线图数据：全部=当前范围内全部品类；单品类=仅渲染该品类（沿用其列表配色）
  const chartList = useMemo(
    () =>
      (selection === 'all' ? chartPrices : chartPrices.filter((i) => i.code === selection)).map(
        (i) => ({ ...i, color: colorMap.get(i.code) }),
      ),
    [selection, chartPrices, colorMap],
  );

  // 走势副标题：当前选中品类名
  const selectionName = chartList.length === 1 ? chartList[0].name : '全部品类';

  // 图表文字加深：与页面 --muted（已在 .sc-page 上覆盖为深色）保持同一口径
  const pagePalette = useMemo<ChartPalette>(() => {
    if (typeof window === 'undefined') return palette;
    const root = document.querySelector('.sc-page');
    if (!root) return palette;
    const v = getComputedStyle(root).getPropertyValue('--muted').trim();
    return v ? { ...palette, label: v } : palette;
  }, [palette, theme]);

  const indexOption = useMemo(
    () => (chartList.length > 0 ? priceIndexOption(chartList, anchorMs, chartDays, pagePalette) : null),
    [chartList, anchorMs, chartDays, pagePalette],
  );

  const rangeLabel = `近 ${chartDays} 天`;

  // 氮气卡片：横轴=华东各地区，纵轴=当日价格；柱顶标注价格 + 日涨跌
  const nRegionColors = useMemo(() => getModuleColors(theme), [theme]);
  // 涨跌语义色：本页 .sc-page 将 --trend-* 覆盖为「橙涨/深绿跌」，需从页面根元素取值，
  // 否则 getTrendColors（读 body）会拿到全局「红涨绿跌」，与列表配色不一致
  const trendColors = useMemo(() => {
    const base = getTrendColors(theme);
    if (typeof window === 'undefined') return base;
    const root = document.querySelector('.sc-page');
    if (!root) return base;
    const cs = getComputedStyle(root);
    return {
      up: cs.getPropertyValue('--trend-up').trim() || base.up,
      down: cs.getPropertyValue('--trend-down').trim() || base.down,
    };
  }, [theme]);
  const nitrogenCard = useMemo(() => {
    if (!nitrogen || !nActiveDate) return null;
    const trend = nitrogen.subjectTrend;
    const idx = trend.findIndex((d) => d.date === nActiveDate);
    if (idx < 0) return null;
    // 涨跌对比对象：所选日期的上一个交易日
    const prev = idx >= 1 ? trend[idx - 1] : undefined;
    const prevMap = new Map((prev?.points ?? []).map((p) => [p.subject, p.value]));
    const day = trend[idx];
    const points = day.points.length > 0 ? day.points : nitrogen.subjects;
    const rows = points
      .map((p) => {
        const pv = prevMap.get(p.subject);
        const change = pv != null && pv !== 0 ? Number((((p.value - pv) / pv) * 100).toFixed(2)) : null;
        return { subject: p.subject, value: p.value, change };
      })
      .sort((a, b) => b.value - a.value);
    return { rows, dayCount: trend.length, date: day.date };
  }, [nitrogen, nActiveDate]);

  const nitrogenOption = useMemo(() => {
    if (!nitrogen || !nitrogenCard || nitrogenCard.rows.length === 0) return null;
    const rows = nitrogenCard.rows;
    return {
      grid: { left: 62, right: 16, top: 50, bottom: 30 },
      tooltip: {
        trigger: 'axis',
        valueFormatter: (v: number | string) => `${fmtValue(Number(v))} ${nitrogen.unit}`,
      },
      xAxis: {
        type: 'category' as const,
        data: rows.map((r) => r.subject),
        ...commonAxis(pagePalette),
        splitLine: { show: false },
      },
      yAxis: {
        type: 'value' as const,
        scale: true,
        name: nitrogen.unit,
        ...commonAxis(pagePalette),
        axisLine: { show: false },
      },
      series: [
        {
          name: '当日价格',
          type: 'bar' as const,
          barMaxWidth: 36,
          // 柱顶两行标注：价格 + 当日涨跌（涨/跌/平各自语义色）
          label: {
            show: true,
            position: 'top' as const,
            lineHeight: 15,
            rich: {
              price: { color: pagePalette.label, fontSize: 11, fontWeight: 600, lineHeight: 15 },
              up: { color: trendColors.up, fontSize: 11, fontWeight: 600, lineHeight: 15 },
              down: { color: trendColors.down, fontSize: 11, fontWeight: 600, lineHeight: 15 },
              flat: { color: pagePalette.label, fontSize: 11, fontWeight: 400, lineHeight: 15 },
            },
            formatter: (p: { dataIndex: number }) => {
              const r = rows[p.dataIndex];
              if (!r) return '';
              const { text, cls } = fmtChange(r.change);
              const arrow = cls === 'up' ? '▲' : cls === 'down' ? '▼' : '—';
              const changeText = cls === 'flat' ? '0.0%' : text;
              return `{price|${fmtValue(r.value)}}\n{${cls}|${arrow} ${changeText}}`;
            },
          },
          data: rows.map((r, i) => ({
            value: r.value,
            itemStyle: {
              color: nRegionColors[i % nRegionColors.length],
              borderRadius: [4, 4, 0, 0],
            },
          })),
        },
      ],
    };
  }, [nitrogen, nitrogenCard, nRegionColors, pagePalette, trendColors]);

  const columns: ColumnsType<IndicatorSeries> = [
    { title: '原材料', width: 180, render: (_, r) => <span style={{ fontWeight: 500 }}>{r.name}</span> },
    { title: '品类分组', width: 110, render: (_, r) => groupLabel(r) },
    { title: '报价来源', width: 150, render: (_, r) => r.sourceName ?? '--' },
    { title: '单位', width: 90, render: (_, r) => r.unit },
    {
      title: '当日均价',
      width: 110,
      align: 'right',
      render: (_, r) => fmtStat(statMap.get(r.code)?.avg),
    },
    {
      title: '周均价',
      width: 110,
      align: 'right',
      render: (_, r) => fmtStat(windowAvg(r.points, anchorMs, 7)),
    },
    {
      title: '月均价',
      width: 110,
      align: 'right',
      render: (_, r) => fmtStat(windowAvg(r.points, anchorMs, 30)),
    },
    {
      title: '涨跌状态',
      width: 110,
      render: (_, r) => <StatusChip change={statMap.get(r.code)?.change ?? null} />,
    },
    { title: '备注', width: 120, render: (_, r) => frequencyOf(r) },
  ];

  const filters: { key: string; label: string }[] = [
    { key: 'all', label: '全部' },
    ...groupsPresent.map((g) => ({ key: g, label: g })),
  ];

  return (
    <>
      <div className="sc-kpi-grid sc-kpi-grid-2" data-testid="sc-kpi">
        <KpiCard
          label={`碳酸锂今日均价${liStat ? ` · ${liStat.ind.name}` : ''}`}
          dot={palette.colors[0]}
          value={fmtStat(liStat?.s?.avg)}
          unit={liStat?.ind.unit || undefined}
        >
          <ChangeChip value={liStat?.s?.change ?? null} />
          <span>日环比</span>
        </KpiCard>
        <KpiCard
          label="监测品类数量"
          dot={palette.colors[1]}
          value={prices.length}
          unit="个"
        >
          <span>覆盖 {groupsPresent.length} 个分组</span>
        </KpiCard>
      </div>

      <div className="sc-panel">
        <div className="sc-panel-head">
          <div className="pill-tabs sc-tabs">
            <button
              type="button"
              className={`pill ${boardTab === 'materials' ? 'active' : ''}`}
              onClick={() => setBoardTab('materials')}
            >
              原材料品类
            </button>
            <button
              type="button"
              className={`pill ${boardTab === 'nitrogen' ? 'active' : ''}`}
              onClick={() => setBoardTab('nitrogen')}
            >
              氮气
            </button>
          </div>
          {boardTab === 'materials' ? (
            <div className="pill-tabs sc-filter">
              {[7, 30].map((d) => (
                <button
                  key={d}
                  type="button"
                  className={`pill ${chartDays === d ? 'active' : ''}`}
                  onClick={() => setChartDays(d)}
                >
                  近 {d} 天
                </button>
              ))}
            </div>
          ) : nDateOptions.length > 0 ? (
            <Select
              size="small"
              value={nActiveDate}
              onChange={(v) => setNDate(v)}
              style={{ minWidth: 132 }}
              options={nDateOptions.map((d) => ({ value: d, label: d }))}
            />
          ) : null}
        </div>
        {boardTab === 'materials' ? (
          <>
            <div className="sc-panel-sub">
              原材料价格指数走势 · 基期=100 · {rangeLabel} · {selectionName}
            </div>
            <div className="sc-market-split">
              <div className="sc-market-chart">
            {indexOption ? (
              <LazyChart height={360} option={indexOption} />
            ) : (
              <EmptyState title="暂无走势数据" description="价格时序写入后此处展示指数走势。" />
            )}
          </div>
          <div className="sc-market-side">
            <div className="sc-side-title">监测原材料品类</div>
            <div className="sc-cat-list">
              <button
                type="button"
                className={`sc-cat-item ${selection === 'all' ? 'active' : ''}`}
                onClick={() => onSelect('all')}
              >
                <span className="sc-cat-name">全部</span>
                <span className="sc-cat-avg">{chartPrices.length} 个品类</span>
                <span className="sc-cat-change flat">全部曲线</span>
              </button>
              {chartPrices.map((i) => {
                const s = statMap.get(i.code);
                const { text, cls } = fmtChange(s?.change ?? null);
                const arrow = cls === 'up' ? '▲' : cls === 'down' ? '▼' : '—';
                return (
                  <button
                    key={i.code}
                    type="button"
                    className={`sc-cat-item ${selection === i.code ? 'active' : ''}`}
                    onClick={() => onSelect(i.code)}
                  >
                    <span
                      className="sc-cat-dot"
                      style={{ background: colorMap.get(i.code) }}
                    />
                    <span className="sc-cat-name">{i.name}</span>
                    <span className="sc-cat-avg">
                      {s?.avg != null ? fmtValue(s.avg) : '--'}
                      <em>{i.unit}</em>
                    </span>
                    <span className={`sc-cat-change ${cls}`}>
                      {arrow} {cls === 'flat' ? '0.0%' : text}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        </div>
          </>
        ) : nitrogen && nitrogenCard ? (
          <>
            <div className="sc-panel-sub">
              卓创氮气 · 华东各地区价格（{nitrogen.unit}）· {nActiveDate} · 柱顶标注当日涨跌
            </div>
            <div className="sc-market-split">
              <div className="sc-market-chart">
                {nitrogenOption ? (
                  <LazyChart height={360} option={nitrogenOption} />
                ) : (
                  <EmptyState title="暂无地区走势" description="采集到多个交易日数据后此处展示。" />
                )}
              </div>
              <div className="sc-market-side">
                {commentary && (commentary.factors || commentary.trend) ? (
                  <div className="sc-commentary">
                    {commentary.factors ? (
                      <div className="sc-comment-block">
                        <div className="sc-comment-title">影响当期市场价格变化的关键因素</div>
                        {factorItems.length > 0 ? (
                          <div className="sc-factor-list">
                            {factorItems.map((f) => (
                              <div key={f.label} className="sc-factor-item">
                                <div className="sc-factor-label">{f.label}</div>
                                <div className="sc-factor-body">{f.body}</div>
                              </div>
                            ))}
                          </div>
                        ) : (
                          <p className="sc-comment-body">{commentary.factors}</p>
                        )}
                      </div>
                    ) : null}
                    {commentary.trend ? (
                      <div className="sc-comment-block">
                        <div className="sc-comment-title">趋势预判</div>
                        <p className="sc-comment-body">{commentary.trend}</p>
                      </div>
                    ) : null}
                  </div>
                ) : (
                  <EmptyState title="暂无行情点评" description="采集到卓创早间提示后此处展示。" />
                )}
              </div>
            </div>
          </>
        ) : (
          <EmptyState title="暂无氮气数据" description="采集到氮气地区数据后此处展示。" />
        )}
      </div>

      <div className="sc-panel">
        <div className="sc-panel-head">
          <div>
            <h3>核心品类监测明细</h3>
            <div className="sc-panel-sub">当日均价、周/月均价与涨跌状态一览</div>
          </div>
          <div className="pill-tabs sc-filter">
            {filters.map((f) => (
              <button
                key={f.key}
                type="button"
                className={`pill ${groupFilter === f.key ? 'active' : ''}`}
                onClick={() => setGroupFilter(f.key)}
              >
                {f.label}
              </button>
            ))}
          </div>
        </div>
        <Table<IndicatorSeries>
          size="middle"
          rowKey="code"
          columns={columns}
          dataSource={scopePrices}
          pagination={false}
          scroll={{ x: 'max-content' }}
        />
      </div>
    </>
  );
}

/* ---------------- SC-002 供需与库存 ---------------- */

/** 月度指标小表：由月度时序派生（月份 / 数值 / 环比），用于锂产品进口等 */
function MonthlyTable({ ind, title, label }: { ind: IndicatorSeries; title: string; label: string }) {
  const pts = ind.points.slice(-3);
  // 取展示窗口的前一月：slice(-(k+1), -1) 与 pts 一一错位对齐（k = pts.length）
  const prev = ind.points.slice(-(pts.length + 1), -1);
  interface Row { month: string; value: number; mom: number | null }
  const dataSource: Row[] = pts.map((p, i) => {
    const momNum = prev[i] != null ? (p.value / prev[i].value - 1) * 100 : null;
    return {
      month: p.date.slice(0, 7),
      value: p.value,
      mom: momNum != null && Number.isFinite(momNum) ? Number(momNum.toFixed(1)) : null,
    };
  });
  const columns: ColumnsType<Row> = [
    { title: '月份', dataIndex: 'month' },
    { title: `${label}（${ind.unit}）`, dataIndex: 'value', render: (v: number) => fmtValue(v) },
    {
      title: '环比',
      dataIndex: 'mom',
      width: 90,
      render: (v: number | null) => {
        if (v == null) return '--';
        return <span className={v >= 0 ? 'sc-up' : 'sc-down'}>{v > 0 ? '+' : ''}{v}%</span>;
      },
    },
  ];
  return (
    <div>
      <div className="sc-subhead">{title}</div>
      <Table<Row> size="small" rowKey="month" columns={columns} dataSource={dataSource} pagination={false} />
    </div>
  );
}

/** 碳酸锂供给月度表：排产 / 产量 / 开工率 / 产能多序列按月份合并为宽表（仅取各序列共有月份） */
function SupplyTable({ inds }: { inds: IndicatorSeries[] }) {
  const months = inds[0].points
    .map((p) => p.date)
    .filter((m) => inds.every((i) => i.points.some((p) => p.date === m)));
  interface Row { month: string; values: Array<number | null> }
  const dataSource: Row[] = months.map((m) => ({
    month: m.slice(0, 7),
    values: inds.map((i) => i.points.find((p) => p.date === m)?.value ?? null),
  }));
  const columns: ColumnsType<Row> = [
    { title: '月份', dataIndex: 'month' },
    ...inds.map((i, idx) => ({
      title: `${i.name.replace(/^碳酸锂/, '')}（${i.unit}）`,
      render: (_: unknown, r: Row) => {
        const v = r.values[idx];
        return v == null ? '--' : fmtValue(v);
      },
    })),
  ];
  return (
    <div>
      <div className="sc-subhead">碳酸锂供给（SMM，月度）</div>
      <Table<Row> size="small" rowKey="month" columns={columns} dataSource={dataSource} pagination={false} />
    </div>
  );
}

/** 碳酸锂供需平衡表：供给 / 需求逐月对比，平衡 = 供给 − 需求 */
function BalanceTable({ sup, dem }: { sup: IndicatorSeries; dem: IndicatorSeries }) {
  const months = sup.points
    .map((p) => p.date)
    .filter((m) => dem.points.some((p) => p.date === m));
  interface Row { month: string; supply: number | null; demand: number | null; balance: number | null }
  const dataSource: Row[] = months.map((m) => {
    const s = sup.points.find((p) => p.date === m)?.value ?? null;
    const d = dem.points.find((p) => p.date === m)?.value ?? null;
    return {
      month: m.slice(0, 7),
      supply: s,
      demand: d,
      balance: s != null && d != null ? Number((s - d).toFixed(2)) : null,
    };
  });
  const columns: ColumnsType<Row> = [
    { title: '月份', dataIndex: 'month' },
    { title: `供给（${sup.unit}）`, dataIndex: 'supply', render: (v: number | null) => (v == null ? '--' : fmtValue(v)) },
    { title: `需求（${dem.unit}）`, dataIndex: 'demand', render: (v: number | null) => (v == null ? '--' : fmtValue(v)) },
    {
      title: '平衡（供给−需求）',
      dataIndex: 'balance',
      width: 120,
      render: (v: number | null) => {
        if (v == null) return '--';
        return <span className={v >= 0 ? 'sc-up' : 'sc-down'}>{v > 0 ? '+' : ''}{fmtValue(v)}</span>;
      },
    },
  ];
  return (
    <div>
      <div className="sc-subhead">碳酸锂供需平衡（SMM，月度）</div>
      <Table<Row> size="small" rowKey="month" columns={columns} dataSource={dataSource} pagination={false} />
    </div>
  );
}

function InventorySection({ supply, embedded }: { supply: IndicatorSeries[]; embedded?: boolean }) {
  const { theme } = useTheme();
  const palette = moduleChartPalette(theme, 2);
  const [block, setBlock] = useState<InventoryBlock | null>(null);
  const [error, setError] = useState<string | null>(null);

  // 供给类指标拆分：供给月度表 / 供需平衡 / 进口
  const supplyRows = supply.filter((i) => /排产|产量|开工率|产能/.test(i.name));
  const balanceSup = supply.find((i) => /供给/.test(i.name)) ?? null;
  const balanceDem = supply.find((i) => /需求/.test(i.name)) ?? null;
  const importInd = supply.find((i) => /进口/.test(i.name)) ?? null;

  useEffect(() => {
    let cancelled = false;
    fetchInventory()
      .then((d) => { if (!cancelled) setBlock(d); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); });
    return () => { cancelled = true; };
  }, []);

  const option = useMemo(() => (block ? inventoryOption(block, palette) : null), [block, palette]);

  const badges = useMemo(() => {
    if (!block) return [];
    return [...new Set(block.series.map((s) => s.sourceName).filter(Boolean))] as string[];
  }, [block]);

  // 社会库存合计统计：堆叠各环节逐期求和，展示最新期合计与周环比
  const invStat = useMemo(() => {
    if (!block) return null;
    const members = block.series.filter((s) => s.stack);
    if (members.length === 0) return null;
    const totals = block.months.map((_, idx) =>
      members.reduce((sum, m) => sum + (m.data[idx] ?? 0), 0),
    );
    const latest = totals.at(-1) ?? 0;
    const prev = totals.length >= 2 ? totals.at(-2) ?? null : null;
    const wow = prev != null && prev !== 0 ? Number(((latest / prev - 1) * 100).toFixed(1)) : null;
    return { latest, wow, unit: members[0].unit };
  }, [block]);

  // 库存环节占比：各堆叠环节最新一期的库存构成
  const shareOption = useMemo(() => {
    if (!block) return null;
    const members = block.series.filter((s) => s.stack);
    if (members.length === 0) return null;
    const idx = block.months.length - 1;
    const data = members.map((m) => ({ name: m.name, value: m.data[idx] ?? 0 }));
    if (data.every((d) => !d.value)) return null;
    return distPieOption(data, palette);
  }, [block, palette]);

  // 碳酸锂供给最新值 + 月环比
  const supplyStat = useMemo(() => {
    if (!balanceSup || balanceSup.latestValue == null) return null;
    return { value: balanceSup.latestValue, unit: balanceSup.unit, mom: balanceSup.momChange };
  }, [balanceSup]);

  // 供需缺口 = 最新供给 − 最新需求
  const gapStat = useMemo(() => {
    if (!balanceSup || !balanceDem) return null;
    const s = balanceSup.points.at(-1);
    const d = balanceDem.points.at(-1);
    if (!s || !d) return null;
    return { value: Number((s.value - d.value).toFixed(2)), unit: balanceSup.unit };
  }, [balanceSup, balanceDem]);

  const hasTables =
    supplyRows.length > 0 || (!!balanceSup && !!balanceDem) || !!importInd;

  return (
    <div data-testid="sc-inventory">
      {embedded ? (
        <div className="section-head">
          <h3 className="section-title">供需与库存</h3>
          <div className="sc-badges">
            {badges.map((s) => (
              <Tag key={s} style={{ fontSize: 11 }}>{s}</Tag>
            ))}
          </div>
        </div>
      ) : (
        <div className="page-head">
          <div>
            <h1>供需与库存</h1>
            <div className="sub">社会库存堆叠走势 · 排产与供需平衡明细</div>
          </div>
          <div className="sc-badges">
            {badges.map((s) => (
              <Tag key={s} style={{ fontSize: 11 }}>{s}</Tag>
            ))}
          </div>
        </div>
      )}
      {error ? (
        <EmptyState title="库存数据加载失败" description={error} />
      ) : !block ? (
        <SectionSpin />
      ) : (
        <>
          <div className="sc-kpi-grid" data-testid="sc-inv-stat">
            {invStat && (
              <KpiCard
                label="社会库存合计"
                dot={palette.colors[0]}
                value={Math.round(invStat.latest).toLocaleString('zh-CN')}
                unit={invStat.unit}
              >
                <ChangeChip value={invStat.wow} />
                <span>较上周</span>
              </KpiCard>
            )}
            {supplyStat && (
              <KpiCard
                label="碳酸锂供给量"
                dot={palette.colors[2]}
                value={fmtValue(supplyStat.value)}
                unit={supplyStat.unit}
              >
                <ChangeChip value={supplyStat.mom} />
                <span>月环比</span>
              </KpiCard>
            )}
            {gapStat && (
              <KpiCard
                label="供需缺口"
                dot={palette.colors[3]}
                value={fmtValue(gapStat.value)}
                unit={gapStat.unit}
              >
                <span>最新供给 − 需求</span>
              </KpiCard>
            )}
          </div>

          <div className={shareOption ? 'sc-split' : undefined}>
            <div className="sc-panel">
              <div className="sc-panel-head">
                <div>
                  <h3>供需与库存走势</h3>
                  <div className="sc-panel-sub">同环节堆叠展示，库存与供给叠加对比</div>
                </div>
              </div>
              {option ? (
                <LazyChart height={320} option={option} />
              ) : (
                <EmptyState title="暂无库存数据" description="库存序列写入后此处展示组合图。" />
              )}
            </div>
            {shareOption && (
              <div className="sc-panel">
                <div className="sc-panel-head">
                  <div>
                    <h3>库存环节占比</h3>
                    <div className="sc-panel-sub">最新一期各环节库存占比</div>
                  </div>
                </div>
                <LazyChart height={320} option={shareOption} />
              </div>
            )}
          </div>

          {hasTables && (
            <div className="sc-panel">
              <div className="sc-panel-head">
                <div>
                  <h3>供需与库存明细</h3>
                  <div className="sc-panel-sub">月度供给 / 供需平衡与进口</div>
                </div>
              </div>
              {supplyRows.length > 0 && (
                <div className="sc-duo">
                  <SupplyTable inds={supplyRows} />
                </div>
              )}
              {((balanceSup && balanceDem) || importInd) && (
                <div className="sc-duo">
                  {balanceSup && balanceDem && <BalanceTable sup={balanceSup} dem={balanceDem} />}
                  {importInd && (
                    <MonthlyTable ind={importInd} title="锂产品进口（海关总署，月度）" label="进口量" />
                  )}
                </div>
              )}
            </div>
          )}
        </>
      )}
    </div>
  );
}

/* ---------------- SC-004 供应商档案 ---------------- */

/** 综合风险分（0-100）→ 档案头卡 / 风险徽标配色 */
function riskMeta(score: number): { cls: string; color: string; label: string } {
  if (score >= 60) return { cls: 'risk-high', color: 'red', label: '高风险' };
  if (score >= 40) return { cls: 'risk-medium', color: 'orange', label: '中风险' };
  return { cls: 'risk-low', color: 'green', label: '低风险' };
}

/** 财报数值：null=未披露；负数红色（如投资/筹资活动净流出、净亏损） */
function fmtFin(v: number | null): string {
  if (v == null) return '--';
  return v.toLocaleString('zh-CN', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
}

/** 通用财报表卡（利润表 / 现金流量表 / 主要指标共用） */
function FinTableCard({ title, table }: { title: string; table: FinTable }) {
  const columns: ColumnsType<{ item: string; data: (number | null)[] }> = [
    { title: '科目', dataIndex: 'item', key: 'item', width: 220 },
    ...table.periods.map((p, i) => ({
      title: p,
      key: p,
      align: 'right' as const,
      render: (_: unknown, r: { item: string; data: (number | null)[] }) => {
        const v = r.data[i];
        if (v == null) return '--';
        return <span className={v < 0 ? 'sc-down' : undefined}>{fmtFin(v)}</span>;
      },
    })),
  ];
  return (
    <div className="sup-card">
      <h4 className="sc-subhead">{title}</h4>
      <Table
        size="small"
        pagination={false}
        rowKey="item"
        columns={columns}
        dataSource={table.rows}
      />
    </div>
  );
}

/** 司法风险统计 chip（红 = 数量越多风险越大，0 = 安全绿） */
function JudicialChip({ label, count }: { label: string; count: number }) {
  const cls = count > 0 ? (count >= 3 ? 'risk-high' : 'risk-medium') : 'risk-low';
  return (
    <div className={`sup-stat-chip ${cls}`}>
      <span className="sup-stat-num">{count}</span>
      <span className="sup-stat-label">{label}</span>
    </div>
  );
}

function SuppliersSection() {
  const [list, setList] = useState<SupplierListItem[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [profile, setProfile] = useState<SupplierProfile | null>(null);
  const [profileError, setProfileError] = useState<string | null>(null);

  // 搜索下拉数据源：供应商列表（后端落库快照）
  useEffect(() => {
    let cancelled = false;
    fetchSuppliers()
      .then((d) => {
        if (cancelled) return;
        setList(d.suppliers);
        if (d.suppliers.length > 0) setSelectedId(d.suppliers[0].id);
      })
      .catch((e) => { if (!cancelled) setListError(getErrorMessage(e)); });
    return () => { cancelled = true; };
  }, []);

  // 切换供应商后加载完整档案
  useEffect(() => {
    if (selectedId == null) return;
    let cancelled = false;
    setProfile(null);
    setProfileError(null);
    fetchSupplierProfile(selectedId)
      .then((p) => { if (!cancelled) setProfile(p); })
      .catch((e) => { if (!cancelled) setProfileError(getErrorMessage(e)); });
    return () => { cancelled = true; };
  }, [selectedId]);

  const lawsuitCols: ColumnsType<SupplierProfile['judicial']['lawsuits'][number]> = [
    { title: '案号', dataIndex: 'caseNo', key: 'caseNo', width: 200 },
    { title: '案件身份', dataIndex: 'caseRole', key: 'caseRole', width: 90 },
    { title: '案由', dataIndex: 'cause', key: 'cause' },
    { title: '法院', dataIndex: 'court', key: 'court' },
    { title: '立案日期', dataIndex: 'date', key: 'date', width: 100 },
    {
      title: '涉案金额',
      dataIndex: 'amount',
      key: 'amount',
      width: 110,
      render: (v: string | null) => v ?? '--',
    },
  ];

  const shareholderCols: ColumnsType<SupplierProfile['equity']['shareholders'][number]> = [
    { title: '股东名称（向上穿透）', dataIndex: 'name', key: 'name' },
    { title: '类型', dataIndex: 'type', key: 'type', width: 80 },
    {
      title: '持股比例',
      dataIndex: 'ratio',
      key: 'ratio',
      width: 100,
      align: 'right',
      render: (v: number) => `${v}%`,
    },
  ];

  const investmentCols: ColumnsType<SupplierProfile['equity']['investments'][number]> = [
    { title: '被投企业（对外投资）', dataIndex: 'name', key: 'name' },
    {
      title: '持股比例',
      dataIndex: 'ratio',
      key: 'ratio',
      width: 100,
      align: 'right',
      render: (v: number) => `${v}%`,
    },
    { title: '认缴出资', dataIndex: 'capital', key: 'capital', width: 130 },
    { title: '状态', dataIndex: 'status', key: 'status', width: 80 },
  ];

  const violationCols: ColumnsType<NonNullable<SupplierProfile['financial']>['violations'][number]> = [
    { title: '日期', dataIndex: 'date', key: 'date', width: 100 },
    { title: '处罚机构', dataIndex: 'agency', key: 'agency', width: 150 },
    { title: '类型', dataIndex: 'type', key: 'type', width: 110 },
    { title: '事由', dataIndex: 'description', key: 'description' },
    { title: '处理措施', dataIndex: 'measure', key: 'measure', width: 180 },
  ];

  return (
    <section className="sc-section" data-testid="sc-suppliers">
      <div className="section-head">
        <h3 className="section-title">供应商档案</h3>
        <span className="sc-section-note">
          数据规划来自天眼查 API：司法风险周度更新，股权穿透 / 信用报告 / 财报月度更新
        </span>
      </div>
      {listError ? (
        <EmptyState title="供应商列表加载失败" description={listError} />
      ) : !list ? (
        <SectionSpin />
      ) : (
        <>
          {/* 供应商搜索（按名称过滤，选中后加载该供应商完整档案） */}
          <div className="sup-search">
            <Select
              showSearch
              value={selectedId ?? undefined}
              placeholder="搜索并选择供应商"
              style={{ minWidth: 360 }}
              options={list.map((s) => ({ value: s.id, label: s.name }))}
              onChange={(v) => setSelectedId(v as number)}
              optionFilterProp="label"
              notFoundContent="未找到匹配的供应商"
            />
          </div>
          {profileError ? (
            <EmptyState title="供应商档案加载失败" description={profileError} />
          ) : !profile ? (
            <SectionSpin />
          ) : (
            <div className="sup-profile" data-testid="supplier-profile">
              {/* 工商基础档案 + 综合信用摘要（信用报告 API 1035） */}
              <div className={`sup-head-card ${riskMeta(profile.riskScore).cls}`}>
                <div className="sup-head-line">
                  <span className="sup-title">{profile.name}</span>
                  <Tag color={profile.listed ? 'blue' : 'default'}>
                    {profile.listed ? '上市公司' : '非上市'}
                  </Tag>
                  <Tag>{profile.status}</Tag>
                  <span className={`sup-risk-badge ${riskMeta(profile.riskScore).cls}`}>
                    {riskMeta(profile.riskScore).label} · 综合风险分 {profile.riskScore}
                  </span>
                </div>
                <div className="sup-info-grid">
                  <div><span>统一社会信用代码</span>{profile.creditCode}</div>
                  <div><span>法定代表人</span>{profile.legalRep}</div>
                  <div><span>注册资本</span>{profile.creditReport.registeredCapital}</div>
                  <div><span>成立日期</span>{profile.creditReport.foundedDate}</div>
                  <div>
                    <span>员工人数</span>
                    {profile.creditReport.employeeCount?.toLocaleString() ?? '--'}
                  </div>
                  <div><span>注册地址</span>{profile.creditReport.registeredAddress}</div>
                </div>
                <div className="sup-scope"><span>经营范围</span>{profile.creditReport.businessScope}</div>
                <p className="sup-summary">{profile.creditReport.summary}</p>
                <div className="sup-report-note">
                  信用报告基准日 {profile.creditReport.reportDate}（月度更新）
                </div>
              </div>

              {/* 司法风险（API 1002 · 周度） */}
              <div className="sup-block">
                <h4 className="sc-subhead">
                  司法风险 <span className="sup-freq-tag">周度更新</span>
                </h4>
                <div className="sup-stat-chips">
                  <JudicialChip label="法律诉讼" count={profile.judicial.lawsuitCount} />
                  <JudicialChip label="失信被执行人" count={profile.judicial.dishonestCount} />
                  <JudicialChip label="被执行人" count={profile.judicial.executedCount} />
                </div>
                <Table
                  size="small"
                  pagination={false}
                  rowKey="caseNo"
                  columns={lawsuitCols}
                  dataSource={profile.judicial.lawsuits}
                  locale={{ emptyText: '暂无法律诉讼记录' }}
                />
                {profile.judicial.dishonest.length > 0 && (
                  <Table
                    style={{ marginTop: 8 }}
                    size="small"
                    pagination={false}
                    rowKey="caseNo"
                    columns={[
                      { title: '失信案号', dataIndex: 'caseNo', key: 'caseNo', width: 200 },
                      { title: '法院', dataIndex: 'court', key: 'court' },
                      { title: '发布日期', dataIndex: 'date', key: 'date', width: 100 },
                      { title: '履行情况', dataIndex: 'performance', key: 'performance' },
                    ]}
                    dataSource={profile.judicial.dishonest}
                  />
                )}
                {profile.judicial.executed.length > 0 && (
                  <Table
                    style={{ marginTop: 8 }}
                    size="small"
                    pagination={false}
                    rowKey="caseNo"
                    columns={[
                      { title: '执行案号', dataIndex: 'caseNo', key: 'caseNo', width: 200 },
                      { title: '法院', dataIndex: 'court', key: 'court' },
                      { title: '立案日期', dataIndex: 'date', key: 'date', width: 100 },
                      {
                        title: '执行标的',
                        dataIndex: 'amount',
                        key: 'amount',
                        width: 120,
                        render: (v: string | null) => v ?? '--',
                      },
                    ]}
                    dataSource={profile.judicial.executed}
                  />
                )}
              </div>

              {/* 股权穿透（API 455 · 月度） */}
              <div className="sup-block">
                <h4 className="sc-subhead">
                  股权穿透 <span className="sup-freq-tag">月度更新</span>
                </h4>
                <div className="sc-duo">
                  <Table
                    size="small"
                    pagination={false}
                    rowKey="name"
                    columns={shareholderCols}
                    dataSource={profile.equity.shareholders}
                  />
                  <Table
                    size="small"
                    pagination={false}
                    rowKey="name"
                    columns={investmentCols}
                    dataSource={profile.equity.investments}
                  />
                </div>
              </div>

              {/* 上市供应商专属财报区（月度）；非上市不适用 */}
              {profile.listed && profile.financial ? (
                <div className="sup-block">
                  <h4 className="sc-subhead">
                    上市供应商财报 <span className="sup-freq-tag">月度更新</span>
                  </h4>
                  <div className="sup-fin-kpis">
                    <div className="sup-fin-kpi">
                      <span>营业收入（{profile.financial.overview.period}）</span>
                      <strong>{profile.financial.overview.revenue} 亿元</strong>
                      <em className={profile.financial.overview.revenueYoY > 0 ? 'sc-up' : 'sc-down'}>
                        同比 {profile.financial.overview.revenueYoY > 0 ? '+' : ''}
                        {profile.financial.overview.revenueYoY}%
                      </em>
                    </div>
                    <div className="sup-fin-kpi">
                      <span>归母净利润</span>
                      <strong>{profile.financial.overview.netProfit} 亿元</strong>
                      <em className={profile.financial.overview.profitYoY > 0 ? 'sc-up' : 'sc-down'}>
                        同比 {profile.financial.overview.profitYoY > 0 ? '+' : ''}
                        {profile.financial.overview.profitYoY}%
                      </em>
                    </div>
                    <div className="sup-fin-kpi">
                      <span>总资产</span>
                      <strong>{profile.financial.overview.totalAssets} 亿元</strong>
                      <em>毛利率 {profile.financial.overview.grossMargin}%</em>
                    </div>
                  </div>
                  {profile.financial.violations.length > 0 && (
                    <Table
                      size="small"
                      pagination={false}
                      rowKey={(r) => `${r.date}-${r.agency}`}
                      columns={violationCols}
                      dataSource={profile.financial.violations}
                    />
                  )}
                  <div className="sc-duo">
                    <FinTableCard title="利润表" table={profile.financial.income} />
                    <FinTableCard title="现金流量表" table={profile.financial.cashflow} />
                  </div>
                  <FinTableCard title="主要指标（季度）" table={profile.financial.keyMetrics} />
                </div>
              ) : (
                <div className="sup-block">
                  <h4 className="sc-subhead">
                    上市供应商财报 <span className="sup-freq-tag">月度更新 · 仅限上市供应商</span>
                  </h4>
                  <p className="sup-unlisted-hint">
                    该供应商为非上市公司，财务简析 / 违规处理 / 利润表 / 现金流量表 / 主要指标等
                    财报数据不适用；信用状况以上方司法风险与信用报告为准。
                  </p>
                </div>
              )}
            </div>
          )}
        </>
      )}
    </section>
  );
}

/* ---------------- 页面入口 ---------------- */

/** 子页 key（导航在侧边栏第二列，路由 /supply-chain/:tab 驱动） */
const SC_TAB_KEYS = ['board', 'suppliers'] as const;

export type SupplyChainTab = (typeof SC_TAB_KEYS)[number];

export function SupplyChainPage() {
  const { tab } = useParams();
  if (tab === 'suppliers') return <SuppliersPage />;
  return <BoardPage />;
}

/** 原材料 / 供需与库存共用：原材料指标列表（含仓单与供给类，按区块二次拆分） */
function useMaterials() {
  const [indicators, setIndicators] = useState<IndicatorSeries[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    fetchMaterials()
      .then((d) => { if (!cancelled) setIndicators(d.indicators); })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); });
    return () => { cancelled = true; };
  }, []);

  return { indicators, error };
}

/** 合并版式看板：页头 + 原材料合并版式 + 供需库存区块（KPI/列表/明细固定当日，走势可选近 7/30 天） */
function BoardPage() {
  const { indicators, error } = useMaterials();
  const [selection, setSelection] = useState<string>('all');

  // 价格类指标（仓单 / 供给类归入供需与库存区块）
  const prices = useMemo(
    () => (indicators ? indicators.filter((i) => !isWarehouseIndicator(i) && !isSupplyIndicator(i)) : null),
    [indicators],
  );
  const supply = useMemo(
    () => (indicators ? indicators.filter(isSupplyIndicator) : []),
    [indicators],
  );

  // 数据更新时间：所有指标时序中的最新日期
  const updateTime = useMemo(() => {
    if (!indicators) return '--';
    let latest = '';
    for (const ind of indicators) {
      for (const p of ind.points) {
        if (p.date && p.date > latest) latest = p.date;
      }
    }
    return latest || '--';
  }, [indicators]);

  // 区间窗口锚点：价格类指标的最新数据日
  const anchorMs = useMemo(() => (prices ? latestDataMs(prices) : 0), [prices]);

  return (
    <div className="page sc-page" data-testid="supply-chain-page">
      <header className="sc-board-head">
        <div className="title-block">
          <div className="eyebrow">SUPPLY CHAIN ANALYTICS</div>
          <h1>供应链原材料 · 供需库存分析看板</h1>
          <p>指标、品类列表与明细为当日数据；走势图支持近 7 天 / 近 30 天切换；氮气按华东各地区价格独立展示</p>
        </div>
        <div className="header-actions">
          <div className="update-tag">
            数据更新：<b>{updateTime}</b>
          </div>
        </div>
      </header>

      {error ? (
        <EmptyState title="原材料数据加载失败" description={error} />
      ) : !prices ? (
        <SectionSpin />
      ) : (
        <>
          {prices.length === 0 ? (
            <EmptyState title="暂无指标数据" description="采集链路写入指标后此处展示市场行情。" />
          ) : (
            <MaterialsBoard
              prices={prices}
              anchorMs={anchorMs}
              selection={selection}
              onSelect={setSelection}
            />
          )}
          <InventorySection supply={supply} embedded />
        </>
      )}
    </div>
  );
}

/** SC-004 供应商档案子页 */
function SuppliersPage() {
  return (
    <div className="page sc-page">
      <SuppliersSection />
    </div>
  );
}
