import { useEffect, useMemo, useState } from 'react';
import { useParams } from 'react-router-dom';
import { Select, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { LazyChart } from '../../components/LazyChart';
import { EmptyState } from '../../components/EmptyState';
import { moduleChartPalette, type ChartPalette } from '../../theme/chartTheme';
import { useTheme } from '../../theme/ThemeProvider';
import { getErrorMessage } from '../../api/client';
import {
  fetchInventory,
  fetchMaterials,
  fetchSuppliers,
  fetchSupplierProfile,
  type IndicatorSeries,
  type InventoryBlock,
  type SupplierListItem,
  type SupplierProfile,
  type FinTable,
} from '../../api/supplyChain';

/**
 * 供应链看板（资讯来源汇总 v0.1 · 操作手册 3.5）：自上而下三大区块
 * SC-001 原材料市场：KPI 卡（核心指标 / 监测品类 / 价格上行 / 30 日区间）
 *        + 价格指数走势折线（基期=100）+ 涨跌分布环形图 + 核心品类明细表（分组筛选）
 * SC-002 供需与库存：KPI 卡（社会库存 / 仓单 / 供给 / 供需缺口）+ 供需库存堆叠走势
 *        + 库存环节占比环形图 + 仓单日报 / 月度供给 / 供需平衡与进口明细表
 * SC-004 供应商档案：搜索选择供应商 → 单供应商完整档案
 *        （工商信用档案 / 司法风险 / 股权穿透 / 上市供应商财报区）
 *        数据规划来自天眼查 API（1002 周度 · 455/1035 月度），后端拉取后落库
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

function matchText(i: IndicatorSeries): string {
  return `${i.code} ${i.name}`;
}

/** 仓单类指标（广期所每日数据）→ 渲染进供需与库存区块的仓单日报表 */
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

/** 更新频率：优先取接口 frequency 字段，缺失时按来源渠道推断（对应需求表的频率约定） */
function frequencyOf(i: IndicatorSeries): string {
  if (i.frequency) return i.frequency;
  const s = i.sourceName || '';
  if (/广期所/.test(s)) return '每日';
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

/** 归一化到基期=100：截取近 N 天窗口，首个数据点映射为 100 */
function normalizeIndexPoints(
  points: { date: string; value: number }[],
  days: number,
): [string, number][] {
  const from = Date.now() - days * 24 * 60 * 60 * 1000;
  const win = points.filter((p) => new Date(p.date).getTime() >= from);
  if (win.length < 2) return [];
  const base = win[0].value;
  if (!base) return [];
  return win.map((p) => [p.date, Number(((p.value / base) * 100).toFixed(1))]);
}

/** 价格指数走势：多品类归一化到基期=100 的多线对比 */
function priceIndexOption(
  list: { name: string; points: { date: string; value: number }[] }[],
  days: number,
  palette: ChartPalette,
) {
  const series = list
    .map((s, i) => ({
      name: s.name,
      type: 'line',
      smooth: true,
      showSymbol: false,
      emphasis: { focus: 'series' },
      lineStyle: { color: palette.colors[i % palette.colors.length], width: i === 0 ? 2.6 : 1.6 },
      itemStyle: { color: palette.colors[i % palette.colors.length] },
      data: normalizeIndexPoints(s.points, days),
    }))
    .filter((s) => s.data.length >= 2);

  return {
    grid: { left: 44, right: 16, top: 18, bottom: 46 },
    tooltip: { trigger: 'axis', valueFormatter: (v: number) => Number(v).toFixed(1) },
    legend: {
      type: 'scroll',
      bottom: 0,
      itemWidth: 12,
      textStyle: { color: palette.label, fontSize: 11 },
      data: series.map((s) => s.name),
    },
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

/* ---------------- SC-001 原材料市场：KPI 卡 + 价格指数走势 + 明细表 ---------------- */

/** 表格行：指标数据行，或跨全表的分组头行 */
interface MatRow {
  key: string;
  ind?: IndicatorSeries;
  group?: { label: string; freq: string };
}

function ChangeChip({ value }: { value: number | null | undefined }) {
  const { text, cls } = fmtChange(value);
  return <span className={`ind-chip ${cls}`}>{text}</span>;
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

/** 价格走势挑选：核心指标优先，其次每个分组取一个，最多 6 条保持可读 */
function pickIndexSeries(
  indicators: IndicatorSeries[],
  focus: IndicatorSeries | null,
): IndicatorSeries[] {
  const chosen: IndicatorSeries[] = [];
  const seen = new Set<string>();
  const push = (i: IndicatorSeries) => {
    if (seen.has(i.code) || i.points.length < 2) return;
    chosen.push(i);
    seen.add(i.code);
  };
  if (focus) push(focus);
  for (const g of GROUP_ORDER) {
    if (chosen.length >= 6) break;
    const m = indicators.find(
      (i) => groupLabel(i) === g && !seen.has(i.code) && i.points.length >= 2,
    );
    if (m) push(m);
  }
  for (const i of indicators) {
    if (chosen.length >= 6) break;
    push(i);
  }
  return chosen;
}

function MaterialsSection({ indicators }: { indicators: IndicatorSeries[] | null }) {
  const { theme } = useTheme();
  const palette = moduleChartPalette(theme, 1);
  const [groupFilter, setGroupFilter] = useState('all');
  const [windowDays, setWindowDays] = useState(30);

  // 核心指标：碳酸锂价格优先，否则取第一项
  const focus = useMemo(() => {
    if (!indicators || indicators.length === 0) return null;
    return (
      indicators.find((i) => /碳酸锂/.test(matchText(i)) && !isWarehouseIndicator(i) && !isSupplyIndicator(i)) ??
      indicators[0]
    );
  }, [indicators]);

  // 核心指标近 30 日高 / 低点（时序缺失时不渲染）
  const focusRange = useMemo(() => {
    if (!focus) return null;
    const vals = focus.points.map((p) => p.value).filter((v): v is number => v != null);
    if (vals.length === 0) return null;
    return { hi: Math.max(...vals), lo: Math.min(...vals) };
  }, [focus]);

  // 按品类月环比归类涨跌分布
  const stats = useMemo(() => {
    if (!indicators) return null;
    let up = 0;
    let down = 0;
    let flat = 0;
    for (const i of indicators) {
      const c = i.momChange;
      if (c == null || Math.abs(c) < 0.05) flat += 1;
      else if (c > 0) up += 1;
      else down += 1;
    }
    const groups = new Set(indicators.map(groupLabel));
    return { up, down, flat, count: indicators.length, groupCount: groups.size };
  }, [indicators]);

  // 分组选项：GROUP_ORDER 排序，附带未归类分组
  const groupsPresent = useMemo(() => {
    if (!indicators) return [];
    const all = [...new Set(indicators.map(groupLabel))];
    return all.sort((a, b) => groupOrder(a) - groupOrder(b));
  }, [indicators]);

  const dataSource = useMemo<MatRow[]>(() => {
    if (!indicators) return [];
    const groups = new Map<string, IndicatorSeries[]>();
    for (const ind of indicators) {
      const label = groupLabel(ind);
      groups.set(label, [...(groups.get(label) ?? []), ind]);
    }
    const ordered = [...groups.entries()].sort((a, b) => groupOrder(a[0]) - groupOrder(b[0]));
    // 分组头行 + 指标行；分组头首格 colSpan=5，其余列 colSpan=0 由 antd 自动隐藏
    const rows: MatRow[] = [];
    for (const [label, members] of ordered) {
      if (groupFilter !== 'all' && label !== groupFilter) continue;
      rows.push({ key: `group-${label}`, group: { label, freq: frequencyOf(members[0]) } });
      for (const m of members) rows.push({ key: m.code, ind: m });
    }
    return rows;
  }, [indicators, groupFilter]);

  const indexSeries = useMemo(
    () => (indicators ? pickIndexSeries(indicators, focus) : []),
    [indicators, focus],
  );

  const indexOption = useMemo(
    () => (indexSeries.length > 0 ? priceIndexOption(indexSeries, windowDays, palette) : null),
    [indexSeries, windowDays, palette],
  );

  const pieOption = useMemo(
    () =>
      stats
        ? distPieOption(
            [
              { name: '上涨', value: stats.up },
              { name: '下跌', value: stats.down },
              { name: '持平', value: stats.flat },
            ],
            palette,
          )
        : null,
    [stats, palette],
  );

  const hideOnGroup = (r: MatRow) => ({ colSpan: r.group ? 0 : 1 });

  /** 分组头行 colSpan=0 时 antd 仍会调用 render，所有列必须对 r.ind 缺省安全 */
  const withInd = (render: (ind: IndicatorSeries) => React.ReactNode) =>
    (_: unknown, r: MatRow) => (r.ind ? render(r.ind) : null);

  const columns: ColumnsType<MatRow> = [
    {
      title: '指标',
      onCell: (r) => ({ colSpan: r.group ? 5 : 1 }),
      render: (_, r) =>
        r.group ? (
          <div className="sc-group-row">
            <span className="sc-group-name">{r.group.label}</span>
            <span className="sc-group-note">{r.group.freq}</span>
          </div>
        ) : (
          <span style={{ fontWeight: 500 }}>{r.ind?.name}</span>
        ),
    },
    {
      title: '来源',
      width: 110,
      onCell: hideOnGroup,
      render: withInd((ind) => ind.sourceName),
    },
    {
      title: '最新价',
      width: 140,
      onCell: hideOnGroup,
      render: withInd((ind) => (
        <span className="sc-num">
          {ind.latestValue != null ? fmtValue(ind.latestValue) : '--'}
          <span className="sc-num-unit">{ind.unit}</span>
        </span>
      )),
    },
    {
      title: '周环比',
      width: 96,
      onCell: hideOnGroup,
      render: withInd((ind) => <ChangeChip value={ind.weeklyChange} />),
    },
    {
      title: '月环比',
      width: 96,
      onCell: hideOnGroup,
      render: withInd((ind) => <ChangeChip value={ind.momChange} />),
    },
  ];

  const filters: { key: string; label: string }[] = [
    { key: 'all', label: '全部' },
    ...groupsPresent.map((g) => ({ key: g, label: g })),
  ];

  return (
    <div data-testid="sc-materials">
      <div className="page-head">
        <div>
          <h1>原材料市场</h1>
          <div className="sub">核心品类价格监测 · 指标以基期=100 归一化对比近 {windowDays} 天走势</div>
        </div>
      </div>
      {!indicators ? (
        <SectionSpin />
      ) : indicators.length === 0 ? (
        <EmptyState title="暂无指标数据" description="采集链路写入指标后此处展示市场行情。" />
      ) : (
        <>
          <div className="sc-kpi-grid" data-testid="sc-kpi">
            {focus && (
              <KpiCard
                label={`核心指标 · ${focus.name}`}
                dot={palette.colors[0]}
                value={focus.latestValue != null ? fmtValue(focus.latestValue) : '--'}
                unit={focus.unit}
              >
                <ChangeChip value={focus.momChange} />
                <span>月环比</span>
              </KpiCard>
            )}
            <KpiCard label="监测品类" dot={palette.colors[1]} value={stats?.count ?? 0} unit="个">
              <span>覆盖 {stats?.groupCount ?? 0} 个分组</span>
            </KpiCard>
            <KpiCard label="价格上行" dot={palette.colors[2]} value={stats?.up ?? 0} unit="个">
              <span>下跌 {stats?.down ?? 0} · 持平 {stats?.flat ?? 0}</span>
            </KpiCard>
            {focusRange && (
              <KpiCard
                label="30 日区间"
                dot={palette.colors[3]}
                value={`${fmtValue(focusRange.lo)}–${fmtValue(focusRange.hi)}`}
                unit={focus?.unit}
              >
                <span>最低 / 最高</span>
              </KpiCard>
            )}
          </div>

          <div className="sc-split">
            <div className="sc-panel">
              <div className="sc-panel-head">
                <div>
                  <h3>价格指数走势</h3>
                  <div className="sc-panel-sub">按首个数据点归一为 100，展示核心与各分组代表品类</div>
                </div>
                <div className="pill-tabs sc-filter">
                  {[7, 30].map((d) => (
                    <button
                      key={d}
                      type="button"
                      className={`pill ${windowDays === d ? 'active' : ''}`}
                      onClick={() => setWindowDays(d)}
                    >
                      近 {d} 天
                    </button>
                  ))}
                </div>
              </div>
              {indexOption ? (
                <LazyChart height={320} option={indexOption} />
              ) : (
                <EmptyState title="暂无走势数据" description="价格时序写入后此处展示指数走势。" />
              )}
            </div>
            <div className="sc-panel">
              <div className="sc-panel-head">
                <div>
                  <h3>涨跌分布</h3>
                  <div className="sc-panel-sub">按品类月环比归类</div>
                </div>
              </div>
              {pieOption ? (
                <LazyChart height={320} option={pieOption} />
              ) : (
                <EmptyState title="暂无分布数据" description="指标就绪后此处展示涨跌分布。" />
              )}
            </div>
          </div>

          <div className="sc-panel">
            <div className="sc-panel-head">
              <div>
                <h3>核心品类监测明细</h3>
                <div className="sc-panel-sub">最新价、周环比与月环比一览</div>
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
            <Table<MatRow>
              size="middle"
              rowKey="key"
              columns={columns}
              dataSource={dataSource}
              pagination={false}
              onRow={(r) => ({ className: r.group ? 'sc-group-row-tr' : '' })}
            />
          </div>
        </>
      )}
    </div>
  );
}

/* ---------------- SC-002 供需与库存 ---------------- */

/** 广期所仓单日报：由仓单指标的每日时序派生（日期 / 仓单量 / 日变化） */
function WarehouseTable({ ind }: { ind: IndicatorSeries }) {
  const pts = ind.points.slice(-5);
  // 取展示窗口的前一日：slice(-(k+1), -1) 与 pts 一一错位对齐（k = pts.length）
  const prev = ind.points.slice(-(pts.length + 1), -1);
  interface Row { date: string; value: number; change: number | null }
  const dataSource: Row[] = pts.map((p, i) => ({
    date: p.date.slice(5),
    value: p.value,
    change: prev[i] != null ? Number((p.value - prev[i].value).toFixed(2)) : null,
  }));
  const columns: ColumnsType<Row> = [
    { title: '日期', dataIndex: 'date', width: 70 },
    { title: `仓单量（${ind.unit}）`, dataIndex: 'value', render: (v: number) => v.toLocaleString() },
    {
      title: '日变化',
      dataIndex: 'change',
      width: 90,
      render: (v: number | null) => {
        if (v == null) return '--';
        return <span className={v >= 0 ? 'sc-up' : 'sc-down'}>{v > 0 ? '+' : ''}{v.toLocaleString()}</span>;
      },
    },
  ];
  return (
    <div>
      <div className="sc-subhead">广期所仓单日报（每日更新）</div>
      <Table<Row> size="small" rowKey="date" columns={columns} dataSource={dataSource} pagination={false} />
    </div>
  );
}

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

function InventorySection({
  warehouse,
  supply,
}: {
  warehouse: IndicatorSeries | null;
  supply: IndicatorSeries[];
}) {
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

  // 广期所仓单最新值 + 日变化
  const whStat = useMemo(() => {
    if (!warehouse || warehouse.points.length === 0) return null;
    const latest = warehouse.points.at(-1);
    const prev = warehouse.points.at(-2);
    if (!latest) return null;
    const diff = prev ? Number((latest.value - prev.value).toFixed(2)) : null;
    return { value: latest.value, unit: warehouse.unit, diff };
  }, [warehouse]);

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
    !!warehouse || supplyRows.length > 0 || (!!balanceSup && !!balanceDem) || !!importInd;

  return (
    <div data-testid="sc-inventory">
      <div className="page-head">
        <div>
          <h1>供需与库存</h1>
          <div className="sub">社会库存堆叠走势 · 仓单、排产与供需平衡明细</div>
        </div>
        <div className="sc-badges">
          {badges.map((s) => (
            <Tag key={s} style={{ fontSize: 11 }}>{s}</Tag>
          ))}
        </div>
      </div>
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
            {whStat && (
              <KpiCard
                label="广期所仓单"
                dot={palette.colors[1]}
                value={Math.round(whStat.value).toLocaleString('zh-CN')}
                unit={whStat.unit}
              >
                <span className={whStat.diff != null && whStat.diff < 0 ? 'sc-down' : 'sc-up'}>
                  {whStat.diff == null
                    ? '--'
                    : `${whStat.diff > 0 ? '+' : ''}${whStat.diff.toLocaleString('zh-CN')}`}
                </span>
                <span>较前日</span>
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
                  <div className="sc-panel-sub">同环节堆叠展示，库存与仓单叠加对比</div>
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
                  <div className="sc-panel-sub">仓单日报 / 月度供给 / 供需平衡与进口</div>
                </div>
              </div>
              {(warehouse || supplyRows.length > 0) && (
                <div className="sc-duo">
                  {warehouse && <WarehouseTable ind={warehouse} />}
                  {supplyRows.length > 0 && <SupplyTable inds={supplyRows} />}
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
const SC_TAB_KEYS = ['materials', 'inventory', 'suppliers'] as const;

export type SupplyChainTab = (typeof SC_TAB_KEYS)[number];

export function SupplyChainPage() {
  const { tab } = useParams();
  if (tab === 'inventory') return <InventoryPage />;
  if (tab === 'suppliers') return <SuppliersPage />;
  return <MaterialsPage />;
}

/** 原材料市场 / 供需与库存共用：原材料指标列表（含仓单与供给类，按区块二次拆分） */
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

/** SC-001 原材料市场子页 */
function MaterialsPage() {
  const { indicators, error } = useMaterials();
  // 价格类指标（仓单 / 供给类归入供需与库存子页）
  const prices = indicators
    ? indicators.filter((i) => !isWarehouseIndicator(i) && !isSupplyIndicator(i))
    : null;

  return (
    <div className="page sc-page" data-testid="supply-chain-page">
      {error ? (
        <EmptyState title="原材料数据加载失败" description={error} />
      ) : (
        <MaterialsSection indicators={prices} />
      )}
    </div>
  );
}

/** SC-002 供需与库存子页 */
function InventoryPage() {
  const { indicators, error } = useMaterials();
  // 仓单 / 供给类指标归入本页
  const warehouse = indicators?.find(isWarehouseIndicator) ?? null;
  const supply = indicators ? indicators.filter(isSupplyIndicator) : [];

  return (
    <div className="page sc-page">
      {error ? (
        <EmptyState title="供需与库存数据加载失败" description={error} />
      ) : (
        <InventorySection warehouse={warehouse} supply={supply} />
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
