import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Input, Space, Table, Tag, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { api } from '../../api/client';
import type { CrawlerLog } from '../../api/types';
import { EmptyState } from '../../components/EmptyState';
import { ErrorState } from '../../components/ErrorState';
import { ListSkeleton } from '../../components/ListSkeleton';

const STATUS_META: Record<string, { color: string; label: string }> = {
  SUCCESS: { color: 'green', label: '成功' },
  PARTIAL: { color: 'orange', label: '部分失败' },
  FAILED: { color: 'red', label: '失败' },
};

function parseErrors(raw: string | null): string[] {
  if (!raw) return [];
  try {
    const arr = JSON.parse(raw);
    return Array.isArray(arr) ? arr.map(String) : [String(arr)];
  } catch {
    return [raw];
  }
}

/** 爬虫任务日志页（替代原死信队列管理）：一次采集触发一行，失败信源与原因可追溯。 */
export function CrawlerLogPage() {
  const [query, setQuery] = useState({});

  const logs = useQuery({
    queryKey: ['admin-crawler-logs', query],
    queryFn: () =>
      api.get<never, CrawlerLog[]>('/v1/admin/crawler-logs', {
        params: { limit: 100, ...query },
      }),
  });

  return (
    <>
      <div className="page-head">
        <div>
          <h1>爬虫日志</h1>
          <div className="sub">
            每次采集触发一条记录；FAILED/PARTIAL 行展开可查看失败信源与原因（推送 Java
            失败时爬虫自动重试 3 次）。
          </div>
        </div>
        <Space>
          <Input.Search
            allowClear
            placeholder="信源编码，如 CN-01"
            style={{ width: 200 }}
            onSearch={(v) =>
              setQuery((prev) => ({ ...prev, sourceCode: v || undefined }))
            }
          />
          <Button
            onClick={() => setQuery((prev) => ({ ...prev, status: undefined }))}
          >
            全部状态
          </Button>
          <Button
            onClick={() => setQuery((prev) => ({ ...prev, status: 'FAILED' }))}
          >
            仅看失败
          </Button>
          <Button
            icon={<ReloadOutlined />}
            onClick={() => logs.refetch()}
          />
        </Space>
      </div>

      <div className="admin-table-wrap">
        {logs.isLoading ? (
          <ListSkeleton rows={6} />
        ) : logs.isError ? (
          <ErrorState error={logs.error} onRetry={() => logs.refetch()} />
        ) : (
          <Table<CrawlerLog>
            rowKey="id"
            dataSource={logs.data ?? []}
            pagination={{ pageSize: 20, showSizeChanger: false }}
            locale={{
              emptyText: (
                <EmptyState
                  title="暂无采集记录"
                  description="触发一次采集后，这里会出现任务日志。"
                />
              ),
            }}
            expandable={{
              rowExpandable: (record) => parseErrors(record.errors).length > 0,
              expandedRowRender: (record) => (
                <Space direction="vertical" size={4} style={{ width: '100%' }}>
                  {parseErrors(record.errors).map((e, i) => (
                    <Typography.Text
                      key={i}
                      type="danger"
                      style={{ fontSize: 12, wordBreak: 'break-all' }}
                    >
                      {e}
                    </Typography.Text>
                  ))}
                </Space>
              ),
            }}
            columns={[
              {
                title: '时间',
                dataIndex: 'startedAt',
                width: 170,
                render: (v: string | null, record) => {
                  const t = v ?? record.createdAt;
                  return t ? new Date(t).toLocaleString() : '—';
                },
              },
              {
                title: '信源',
                dataIndex: 'sourceCode',
                width: 200,
                render: (v: string, record) =>
                  record.sourceName ? `${record.sourceName}（${v}）` : v,
              },
              {
                title: '触发',
                dataIndex: 'triggerType',
                width: 100,
                render: (v: string | null) => v ?? '—',
              },
              {
                title: '状态',
                dataIndex: 'status',
                width: 100,
                filters: [
                  { text: '成功', value: 'SUCCESS' },
                  { text: '部分失败', value: 'PARTIAL' },
                  { text: '失败', value: 'FAILED' },
                ],
                onFilter: (value, record) => record.status === value,
                render: (v: string) => {
                  const meta = STATUS_META[v] ?? { color: 'default', label: v };
                  return <Tag color={meta.color}>{meta.label}</Tag>;
                },
              },
              { title: '抓取', dataIndex: 'fetched', width: 80 },
              { title: '入库', dataIndex: 'published', width: 80 },
              {
                title: '失败',
                dataIndex: 'failed',
                width: 80,
                render: (v: number) =>
                  v > 0 ? <Typography.Text type="danger">{v}</Typography.Text> : v,
              },
            ]}
          />
        )}
      </div>
    </>
  );
}
