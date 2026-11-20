import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Pagination, Select } from 'antd';
import { EmptyState } from '../../components/EmptyState';
import {
  fetchInsights,
  type InsightListItem,
  type InsightPage,
} from '../../api/insight';
import { getErrorMessage } from '../../api/client';
import {
  IMPORTANCE_META,
  POLICY_STATUS_LABELS,
  PUBLISH_STATUS_META,
  label,
} from '../../constants/insight';
import { REGION_LABELS } from '../../constants/analysis';

const CATEGORY_OPTIONS = [
  '政策与监管',
  '电力市场与商业模式',
  '市场规模与需求',
  '项目与招投标',
  '技术与产品',
  '竞争格局与供应链',
  'ESG与合规',
];

const PAGE_SIZE = 10;

/**
 * 事件情报列表页（/analysis/insights）。
 * 真实接口 /api/v1/insights 分页查询，URL 参数驱动筛选（可分享/回退）。
 */
export function InsightsListPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const [data, setData] = useState<InsightPage | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const page = Number(params.get('page') ?? '1');
  const importance = params.get('importance') ?? undefined;
  const region = params.get('region') ?? undefined;
  const category = params.get('category') ?? undefined;
  const policyStatus = params.get('policyStatus') ?? undefined;
  const q = params.get('q') ?? undefined;

  const updateParam = useCallback(
    (key: string, value?: string) => {
      setParams((prev) => {
        const next = new URLSearchParams(prev);
        if (value) next.set(key, value);
        else next.delete(key);
        if (key !== 'page') next.delete('page');
        return next;
      }, { replace: true });
    },
    [setParams],
  );

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    fetchInsights({ page, size: PAGE_SIZE, importance, region, category, policyStatus, q })
      .then((d) => { if (!cancelled) { setData(d); setError(null); } })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, [page, importance, region, category, policyStatus, q]);

  const hasFilter = !!(importance || region || category || policyStatus || q);

  return (
    <div className="insight-list-page">
      <div className="dim-head">
        <h2>事件情报</h2>
        <span className="insight-sub">以独立事件为核心 · AI 实质性分析 · 事实可追溯</span>
      </div>

      {/* 筛选栏 */}
      <div className="insight-filters">
        <Select
          allowClear
          placeholder="重要度"
          style={{ width: 140 }}
          value={importance}
          onChange={(v) => updateParam('importance', v)}
          options={Object.entries(IMPORTANCE_META).map(([k, m]) => ({ value: k, label: m.label }))}
        />
        <Select
          allowClear
          placeholder="区域"
          style={{ width: 120 }}
          value={region}
          onChange={(v) => updateParam('region', v)}
          options={REGION_LABELS.map((r) => ({ value: r, label: r }))}
        />
        <Select
          allowClear
          placeholder="分类"
          style={{ width: 180 }}
          value={category}
          onChange={(v) => updateParam('category', v)}
          options={CATEGORY_OPTIONS.map((c) => ({ value: c, label: c }))}
        />
        <Select
          allowClear
          placeholder="政策状态"
          style={{ width: 150 }}
          value={policyStatus}
          onChange={(v) => updateParam('policyStatus', v)}
          options={Object.entries(POLICY_STATUS_LABELS).map(([k, v]) => ({ value: k, label: v }))}
        />
        <input
          className="insight-search"
          placeholder="搜索情报标题/摘要…"
          defaultValue={q}
          onKeyDown={(e) => {
            if (e.key === 'Enter') updateParam('q', (e.target as HTMLInputElement).value.trim() || undefined);
          }}
        />
      </div>

      {/* 列表 */}
      {loading ? (
        <div style={{ display: 'flex', justifyContent: 'center', padding: 80 }}>
          <div className="ant-spin ant-spin-lg ant-spin-spinning"><span className="ant-spin-dot ant-spin-dot-spin"><i /><i /><i /><i /></span></div>
        </div>
      ) : error ? (
        <EmptyState title="情报加载失败" description={error} />
      ) : !data || data.items.length === 0 ? (
        <EmptyState
          title={hasFilter ? '没有符合筛选条件的情报' : '暂无行业情报'}
          description={hasFilter
            ? '换个筛选条件试试，或清除全部筛选。'
            : 'AI 尚未对采集资讯生成实质性分析情报；生成后这里会按事件展示。'}
        />
      ) : (
        <>
          <div className="insight-card-list" data-testid="insight-card-list">
            {data.items.map((item) => (
              <InsightCard key={item.insightId} item={item} onClick={() => navigate(`/analysis/insights/${item.insightId}`)} />
            ))}
          </div>
          <div className="insight-pagination">
            <Pagination
              current={data.page}
              pageSize={data.size}
              total={data.total}
              showSizeChanger={false}
              onChange={(p) => updateParam('page', p > 1 ? String(p) : undefined)}
            />
          </div>
        </>
      )}
    </div>
  );
}

function InsightCard({ item, onClick }: { item: InsightListItem; onClick: () => void }) {
  const imp = (item.importance && IMPORTANCE_META[item.importance]) || { label: '未定级', color: '#94a3b8' };
  const pub = item.publishStatus ? PUBLISH_STATUS_META[item.publishStatus] : null;
  return (
    <button type="button" className="insight-card" data-testid="insight-card" onClick={onClick}>
      <div className="insight-card-head">
        <span className="insight-badge" style={{ background: `${imp.color}1a`, color: imp.color }}>
          {item.importance ?? 'P-'}
        </span>
        {item.region && (
          <span className="meta-tag">
            {item.region}{item.country ? ` · ${item.country}` : ''}
          </span>
        )}
        {item.category && <span className="insight-card-cat">{item.category}</span>}
        {item.eventDate && <span className="insight-card-date">{item.eventDate}</span>}
        <span className="insight-card-flex" />
        {item.policyStatus && (
          <span className="insight-badge outline">{label(POLICY_STATUS_LABELS, item.policyStatus)}</span>
        )}
        {pub && <span className="insight-badge outline" style={{ color: pub.color, borderColor: pub.color }}>{pub.label}</span>}
      </div>
      <div className="insight-card-title">{item.title}</div>
      {item.summary && <p className="insight-card-summary">{item.summary}</p>}
    </button>
  );
}
