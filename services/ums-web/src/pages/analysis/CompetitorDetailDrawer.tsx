import { useEffect, useMemo, useState } from 'react';
import { Drawer, Select, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { RobotOutlined, StarFilled } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import dayjs from 'dayjs';
import { LazyChart } from '../../components/LazyChart';
import { getErrorMessage } from '../../api/client';
import {
  fetchCompetitorDetail,
  type CompetitorDetail,
  type CompetitorDetailEvent,
} from '../../api/competitor';

/**
 * 企业详情抽屉（竞品页「查看详情」）：企业档案 + 区域竞品位次 + AI 企业研判 +
 * 月度容量柱图 + 全部动态时间线（类型筛选、news 溯源）+ 产品规格表。
 * 数据源 GET /api/v1/analysis/competitor/{id}/detail（服务端一次聚合）。
 */

/** 区域代码 → 中文名（区域位次展示用） */
const REGION_LABELS: Record<string, string> = {
  NAM: '北美',
  AU: '澳洲',
  LATAM: '拉美',
  MEA: '中东非',
  APAC: '亚太',
  EU: '欧洲',
};

/** 动态类型筛选选项（AI 抽取六类原类目 + 全部） */
const CATEGORY_OPTIONS = ['全部', '签约', '订单', '中标', '出货', '新品', '扩产'];

/** AI 研判缺失占位说明（企业级研判卡未生成时回退） */
const COMPANY_INSIGHT_FALLBACK =
  '该企业的 AI 研判每日自动生成：窗口内有新动态后，按调度自动更新（近期动向 / 机会与威胁 / 建议应对）。' +
  '当前该企业研判积累中，暂未生成，可稍后查看或由管理员在管理端手动触发。';

export function CompetitorDetailDrawer({
  competitorId,
  color,
  onClose,
}: {
  competitorId: number | null;
  /** Logo 底色（与竞品卡一致） */
  color: string;
  onClose: () => void;
}) {
  const [data, setData] = useState<CompetitorDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  /** 时间线类型筛选（AI 抽取六类原类目） */
  const [category, setCategory] = useState('全部');

  useEffect(() => {
    if (competitorId == null) {
      // 关闭时清态，避免下次打开闪烁旧数据
      setData(null);
      setError(null);
      setCategory('全部');
      return;
    }
    let cancelled = false;
    setLoading(true);
    fetchCompetitorDetail(competitorId)
      .then((d) => {
        if (!cancelled) {
          setData(d);
          setError(null);
        }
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
  }, [competitorId]);

  /** 时间线数据：按类型筛选（企业已发布动态全量） */
  const timeline = useMemo(() => {
    const list = data?.events ?? [];
    return category === '全部' ? list : list.filter((e) => e.eventCategory === category);
  }, [data, category]);

  /** 月度容量柱图数据（MWh，按月升序） */
  const monthly = data?.monthlyCapacity ?? [];
  const maxMwh = Math.max(0, ...monthly.map((m) => m.mwh));
  const yUnit = maxMwh >= 1000 ? 'GWh' : 'MWh';
  const yFactor = yUnit === 'GWh' ? 1000 : 1;

  /** 产品规格列（同竞品页口径的精简版） */
  const productColumns: ColumnsType<CompetitorDetail['products'][number]> = [
    { title: '产品', dataIndex: 'productName', width: 170 },
    { title: '类型', dataIndex: 'productType', width: 96, render: (v) => (v ? <Tag>{v}</Tag> : '-') },
    { title: '细分', dataIndex: 'segment', width: 76 },
    {
      title: '容量',
      key: 'capacity',
      width: 96,
      render: (_, r) =>
        r.capacityValue != null ? `${r.capacityValue}${r.capacityUnit ?? ''}` : '-',
    },
    { title: '系统效率', dataIndex: 'efficiencyPct', width: 84, render: (v) => (v != null ? `${v}%` : '-') },
    {
      title: '价格(元/Wh)',
      dataIndex: 'pricePerWh',
      width: 100,
      render: (v) => (v != null ? v.toFixed(3) : '-'),
    },
    { title: '技术路线', dataIndex: 'techRoute', width: 150, render: (v) => v ?? '-' },
    { title: '整体方案', dataIndex: 'overallSolution', ellipsis: true, render: (v) => v ?? '-' },
    { title: '安全方案', dataIndex: 'safetyPlan', ellipsis: true, render: (v) => v ?? '-' },
    { title: '核心卖点', dataIndex: 'sellingPoint', ellipsis: true, render: (v) => v ?? '-' },
    { title: '价值定位', dataIndex: 'valuePositioning', ellipsis: true, render: (v) => v ?? '-' },
    { title: '解决痛点', dataIndex: 'painPoint', ellipsis: true, render: (v) => v ?? '-' },
  ];

  return (
    <Drawer
      open={competitorId != null}
      onClose={onClose}
      width={920}
      title={data ? (
        <span className="cp-detail-title">
          <span className="cp-logo sm" style={{ background: color }}>
            {data.profile.logoUrl ? <img src={data.profile.logoUrl} alt="" /> : data.profile.name.slice(0, 1)}
          </span>
          {data.profile.name}
          {data.profile.isKey && <Tag className="cp-detail-key"><StarFilled /> 重点对标</Tag>}
          <Tag color={data.profile.status === 'ACTIVE' ? 'green' : 'default'}>
            {data.profile.status === 'ACTIVE' ? '跟踪中' : '暂停跟踪'}
          </Tag>
        </span>
      ) : '企业详情'}
      destroyOnClose
    >
      {loading && (
        <div className="cp-loading"><Spin /></div>
      )}
      {!loading && error && (
        <p className="cp-empty-note">企业详情加载失败：{error}</p>
      )}
      {!loading && !error && data && (
        <div className="cp-detail">
          {/* 1. 企业档案：细分 / 别名（含 AI 自动学习项）/ 关注理由 / 数据来源 */}
          <section className="cp-detail-block">
            <p className="cp-detail-label">企业档案</p>
            <div className="cp-detail-profile">
              <div className="cp-detail-row">
                <span className="cp-detail-k">覆盖细分</span>
                <span className="cp-detail-v">
                  {data.profile.segments.length
                    ? data.profile.segments.map((s) => <Tag key={s} className="cp-seg-tag">{s}</Tag>)
                    : <span className="cp-dash">未标注</span>}
                </span>
              </div>
              <div className="cp-detail-row">
                <span className="cp-detail-k">别名/简称</span>
                <span className="cp-detail-v">
                  {data.profile.aliases.length
                    ? data.profile.aliases.map((a) => <Tag key={a}>{a}</Tag>)
                    : <span className="cp-dash">暂无</span>}
                </span>
              </div>
              {data.profile.note && (
                <div className="cp-detail-row">
                  <span className="cp-detail-k">关注理由</span>
                  <span className="cp-detail-v">{data.profile.note}</span>
                </div>
              )}
              {data.profile.sourceName && (
                <div className="cp-detail-row">
                  <span className="cp-detail-k">数据来源</span>
                  <span className="cp-detail-v">{data.profile.sourceName}</span>
                </div>
              )}
              {data.regionRanks.length > 0 && (
                <div className="cp-detail-row">
                  <span className="cp-detail-k">区域位次</span>
                  <span className="cp-detail-v cp-rank-tags">
                    {data.regionRanks.map((r) => (
                      <span
                        key={`${r.segment}-${r.region}`}
                        className={`cp-rank-tag${r.isKey ? ' is-key' : ''}`}
                        title={`${r.segment} · ${REGION_LABELS[r.region] ?? r.region} 名单位次${r.isKey ? '（名单重点品牌）' : ''}`}
                      >
                        {r.segment} · {REGION_LABELS[r.region] ?? r.region} 第 {r.rankNo} 位
                      </span>
                    ))}
                  </span>
                </div>
              )}
            </div>
          </section>

          {/* 2. AI 企业研判（未生成时展示占位说明；内容为 AI 推断预判） */}
          <section className="cp-detail-block">
            <div className="cp-detail-block-head">
              <p className="cp-detail-label"><RobotOutlined /> AI 企业研判</p>
              {data.insight && (
                <span className="cp-ai-source">
                  {data.insight.aiModel}
                  {data.insight.generatedAt ? ` · ${dayjs(data.insight.generatedAt).format('YYYY-MM-DD HH:mm')}` : ''}
                </span>
              )}
              <span className="cp-ai-note-badge">AI 推断</span>
            </div>
            {data.insight ? (
              <div className="cp-ai">
                <h4 className="cp-ai-headline">{data.insight.headline}</h4>
                <p className="cp-ai-judgment">{data.insight.judgment}</p>
                <p className="cp-ai-body">{data.insight.analysis}</p>
                <div className="cp-ai-cols">
                  <AiCol title="近期动向" items={data.insight.drivers} />
                  <AiCol title="威胁与风险" tone="risk" items={data.insight.risks} />
                  <AiCol title="建议应对" tone="action" items={data.insight.actions} />
                </div>
              </div>
            ) : (
              <p className="cp-empty-note">{COMPANY_INSIGHT_FALLBACK}</p>
            )}
          </section>

          {/* 3. 月度签约/订单/中标/出货容量柱图 */}
          <section className="cp-detail-block">
            <div className="cp-detail-block-head">
              <p className="cp-detail-label">月度签约/订单容量</p>
              <span className="cp-detail-note">信源事件容量口径（MWh）· 非真实出货</span>
            </div>
            {monthly.length === 0 ? (
              <p className="cp-empty-note">暂无带容量的签约/订单/中标/出货事件，柱图积累中。</p>
            ) : (
              <LazyChart
                height={220}
                option={{
                  tooltip: { trigger: 'axis' },
                  grid: { left: 44, right: 20, top: 24, bottom: 28 },
                  xAxis: { type: 'category', data: monthly.map((m) => m.month), axisTick: { show: false } },
                  yAxis: [{ type: 'value', name: yUnit }],
                  series: [{
                    name: `容量（${yUnit}）`,
                    type: 'bar',
                    barWidth: 18,
                    itemStyle: { color: '#16a34a', borderRadius: [3, 3, 0, 0] },
                    label: { show: true, position: 'top', color: '#14532d', fontSize: 10 },
                    data: monthly.map((m) => +(m.mwh / yFactor).toFixed(2)),
                  }],
                }}
              />
            )}
          </section>

          {/* 4. 全部动态时间线（类型筛选 + 溯源链接） */}
          <section className="cp-detail-block">
            <div className="cp-detail-block-head">
              <p className="cp-detail-label">全部动态（{data.events.length} 条）</p>
              <span className="cp-flex" />
              <Select
                size="small"
                value={category}
                onChange={setCategory}
                style={{ width: 110 }}
                options={CATEGORY_OPTIONS.map((v) => ({ value: v, label: v }))}
              />
            </div>
            {timeline.length === 0 ? (
              <p className="cp-empty-note">该筛选条件下暂无已发布动态。</p>
            ) : (
              <ul className="cp-timeline cp-detail-timeline">
                {timeline.map((e) => (
                  <TimelineItem key={e.id} event={e} />
                ))}
              </ul>
            )}
          </section>

          {/* 5. 产品规格（cp_product_spec 抽取建档） */}
          <section className="cp-detail-block">
            <div className="cp-detail-block-head">
              <p className="cp-detail-label">产品规格（{data.products.length} 款）</p>
              <span className="cp-detail-note">信源抽取建档 · 宁缺毋滥</span>
            </div>
            {data.products.length === 0 ? (
              <p className="cp-empty-note">暂无产品规格数据。</p>
            ) : (
              <Table
                size="small"
                rowKey={(r) => `${r.productName}-${r.segment}`}
                dataSource={data.products}
                pagination={false}
                scroll={{ x: 1240 }}
                columns={productColumns}
              />
            )}
          </section>
        </div>
      )}
    </Drawer>
  );
}

/** 单条动态时间线条目：日期 + P1 徽标 + 标题/摘要 + 容量/区域/来源 + 原文溯源链接 */
function TimelineItem({ event }: { event: CompetitorDetailEvent }) {
  return (
    <li>
      <span className="cp-tl-date">{event.eventDate ? dayjs(event.eventDate).format('YYYY-MM-DD') : '—'}</span>
      <span className="cp-tl-dot" />
      <div className="cp-tl-body">
        <p className="cp-tl-title">
          {event.importance === 'P1' && <span className="cp-p1-badge">P1</span>}
          {event.eventCategory && <Tag className="cp-seg-tag">{event.eventCategory}</Tag>}
          {event.title}
          {event.capacityMwh != null && (
            <span className="cp-ev-cap" title="信源披露容量">{event.capacityMwh} MWh</span>
          )}
        </p>
        {event.summary && <p className="cp-tl-sum">{event.summary}</p>}
        <p className="cp-ev-meta">
          {[event.segment, event.region, event.scenario].filter(Boolean).join(' · ')}
          {event.sourceName ? ` · 来源：${event.sourceName}` : ''}
          {event.confidence != null ? ` · AI 置信度 ${(event.confidence * 100).toFixed(0)}%` : ''}
        </p>
        {event.newsId && (
          <Link className="cp-ev-link" to={`/news/${event.newsId}`} target="_blank">
            查看原文 →
          </Link>
        )}
      </div>
    </li>
  );
}

/** AI 研判要点分组（近期动向/威胁风险/建议应对；空数组兜底） */
function AiCol({ title, items, tone }: { title: string; items: string[]; tone?: 'risk' | 'action' }) {
  return (
    <div className="cp-ai-col">
      <p className={`cp-ai-col-title${tone ? ` is-${tone}` : ''}`}>{title}</p>
      {items.length > 0 ? (
        <ul className="cp-ai-list">
          {items.map((t, i) => <li key={i}>{t}</li>)}
        </ul>
      ) : (
        <p className="cp-empty-note">暂无</p>
      )}
    </div>
  );
}
