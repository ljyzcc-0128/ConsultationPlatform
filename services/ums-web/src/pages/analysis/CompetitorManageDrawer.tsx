import { useCallback, useEffect, useState } from 'react';
import {
  Button,
  Drawer,
  Form,
  Input,
  message,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { PlusOutlined, UploadOutlined } from '@ant-design/icons';
import { getErrorMessage } from '../../api/client';
import {
  createCompetitor,
  deleteCompetitor,
  fetchCompetitorAdminList,
  importCompetitors,
  updateCompetitor,
  type CompetitorAdminRow,
  type CompetitorUpsert,
} from '../../api/competitor';

/**
 * 管理关注企业抽屉（竞品页入口，仅 ADMIN 可见）：
 * 主档列表（含别名/关注理由/位次/动态总数）+ 新增/编辑/删除 + 批量导入（文本粘贴幂等）。
 * 数据源 /api/v1/admin/analysis/competitors（SecurityConfig → ADMIN）。
 */

/** 细分市场选项（与 AI 抽取管道口径一致） */
const SEGMENT_OPTIONS = ['大储', '工商储', '户储'];

/** 批量导入格式说明 */
const IMPORT_HINT =
  '每行一个企业，格式：企业名|细分1/细分2|别名1、别名2（细分与别名词段可省略）。' +
  '示例：华为|大储/工商储|华为数字能源、HUAWEI。已存在的企业会合并别名与细分，不会重复创建。';

/** 编辑表单值（结构即 CompetitorUpsert） */
type EditFormValues = CompetitorUpsert;

export function CompetitorManageDrawer({
  open,
  onClose,
  onSaved,
}: {
  open: boolean;
  onClose: () => void;
  /** 主档变更后回调（父页面刷新竞品卡） */
  onSaved: () => void;
}) {
  const [rows, setRows] = useState<CompetitorAdminRow[]>([]);
  const [loading, setLoading] = useState(false);
  /** 编辑弹窗：undefined=关闭；null=新增；row=编辑 */
  const [editing, setEditing] = useState<CompetitorAdminRow | null | undefined>(undefined);
  /** 批量导入弹窗 */
  const [importOpen, setImportOpen] = useState(false);
  const [importText, setImportText] = useState('');
  const [importing, setImporting] = useState(false);
  const [form] = Form.useForm<EditFormValues>();

  const reload = useCallback(() => {
    setLoading(true);
    fetchCompetitorAdminList()
      .then((d) => setRows(d.list))
      .catch((e) => message.error(`关注企业列表加载失败：${getErrorMessage(e)}`))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    if (open) {
      reload();
    }
  }, [open, reload]);

  /** 打开编辑弹窗（新增/编辑共用一份表单） */
  const openEdit = (row: CompetitorAdminRow | null) => {
    setEditing(row);
    form.setFieldsValue(
      row
        ? {
            name: row.name,
            logoUrl: row.logoUrl,
            isKey: row.isKey,
            segments: row.segments,
            aliases: row.aliases,
            status: row.status,
            note: row.note,
          }
        : {
            name: '',
            logoUrl: null,
            isKey: true,
            segments: [],
            aliases: [],
            status: 'ACTIVE',
            note: null,
          },
    );
  };

  /** 提交新增/编辑 */
  const submitEdit = async () => {
    const values = await form.validateFields();
    const payload: CompetitorUpsert = {
      name: values.name.trim(),
      logoUrl: values.logoUrl?.trim() || null,
      isKey: values.isKey,
      segments: values.segments ?? [],
      aliases: (values.aliases ?? []).map((a) => a.trim()).filter(Boolean),
      status: values.status,
      note: values.note?.trim() || null,
    };
    try {
      const res = editing
        ? await updateCompetitor(editing.id, payload)
        : await createCompetitor(payload);
      if (res.success) {
        message.success(res.message);
        setEditing(undefined);
        reload();
        onSaved();
      } else {
        message.error(res.message);
      }
    } catch (e) {
      message.error(`保存失败：${getErrorMessage(e)}`);
    }
  };

  /** 删除（后端对有动态数据的企业拒绝并提示改 PAUSED） */
  const doDelete = async (row: CompetitorAdminRow) => {
    try {
      const res = await deleteCompetitor(row.id);
      if (res.success) {
        message.success(res.message);
        reload();
        onSaved();
      } else {
        message.warning(res.message);
      }
    } catch (e) {
      message.error(`删除失败：${getErrorMessage(e)}`);
    }
  };

  /** 提交批量导入 */
  const submitImport = async () => {
    if (!importText.trim()) {
      message.warning('请先粘贴名单文本');
      return;
    }
    setImporting(true);
    try {
      const res = await importCompetitors(importText);
      message.success(`导入完成：新增 ${res.inserted} 家，合并 ${res.merged} 家${res.invalid ? `，无效 ${res.invalid} 行` : ''}`);
      setImportOpen(false);
      setImportText('');
      reload();
      onSaved();
    } catch (e) {
      message.error(`导入失败：${getErrorMessage(e)}`);
    } finally {
      setImporting(false);
    }
  };

  const columns: ColumnsType<CompetitorAdminRow> = [
    {
      title: '企业',
      dataIndex: 'name',
      width: 150,
      render: (_, r) => (
        <Space size={6}>
          <span className="cp-logo sm" style={{ background: '#111827' }}>
            {r.logoUrl ? <img src={r.logoUrl} alt="" /> : r.name.slice(0, 1)}
          </span>
          <span className="cp-detail-strong">{r.name}</span>
          {r.isKey && <Tag className="cp-seg-tag">重点</Tag>}
        </Space>
      ),
    },
    {
      title: '细分市场',
      dataIndex: 'segments',
      width: 150,
      render: (v: string[]) =>
        v.length ? v.map((s) => <Tag key={s} className="cp-seg-tag">{s}</Tag>) : '-',
    },
    {
      title: '别名/简称',
      dataIndex: 'aliases',
      width: 220,
      ellipsis: true,
      render: (v: string[]) => (v.length ? v.join('、') : <span className="cp-dash">—</span>),
    },
    {
      title: '关注理由',
      dataIndex: 'note',
      width: 180,
      ellipsis: true,
      render: (v) => v ?? <span className="cp-dash">—</span>,
    },
    {
      title: '区域位次',
      dataIndex: 'regionRanks',
      width: 210,
      render: (ranks: CompetitorAdminRow['regionRanks']) =>
        ranks.length
          ? ranks.slice(0, 4).map((r) => (
              <span key={`${r.segment}-${r.region}`} className="cp-rank-tag">
                {r.segment}·{r.region} {r.rankNo}
              </span>
            ))
          : <span className="cp-dash">—</span>,
    },
    {
      title: '动态数',
      dataIndex: 'eventCount',
      width: 72,
      align: 'right',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (v: string) => (
        <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v === 'ACTIVE' ? '跟踪中' : '暂停'}</Tag>
      ),
    },
    {
      title: '操作',
      key: 'action',
      width: 168,
      render: (_, r) => (
        <Space size={4}>
          <Button size="small" type="link" onClick={() => openEdit(r)}>编辑</Button>
          <Button
            size="small"
            type="link"
            onClick={async () => {
              // 状态快捷切换（启用/停用走编辑通道，仅改 status）
              try {
                const res = await updateCompetitor(r.id, {
                  name: r.name,
                  logoUrl: r.logoUrl,
                  isKey: r.isKey,
                  segments: r.segments,
                  aliases: r.aliases,
                  status: r.status === 'ACTIVE' ? 'PAUSED' : 'ACTIVE',
                  note: r.note,
                });
                if (res.success) {
                  message.success(r.status === 'ACTIVE' ? '已暂停跟踪' : '已恢复跟踪');
                  reload();
                  onSaved();
                } else {
                  message.error(res.message);
                }
              } catch (e) {
                message.error(`操作失败：${getErrorMessage(e)}`);
              }
            }}
          >
            {r.status === 'ACTIVE' ? '停用' : '启用'}
          </Button>
          <Popconfirm
            title="确认删除该企业？"
            description={r.eventCount > 0 ? `该企业已有 ${r.eventCount} 条动态，无法删除` : '删除后不可恢复'}
            disabled={r.eventCount > 0}
            onConfirm={() => doDelete(r)}
          >
            <Button size="small" type="link" danger disabled={r.eventCount > 0}>删除</Button>
          </Popconfirm>
        </Space>
      ),
    },
  ];

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={1080}
      title="管理关注企业"
      destroyOnClose
      extra={
        <Space>
          <Button icon={<UploadOutlined />} onClick={() => setImportOpen(true)}>批量导入</Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => openEdit(null)}>新增企业</Button>
        </Space>
      }
    >
      <Table
        size="small"
        rowKey="id"
        loading={loading}
        dataSource={rows}
        pagination={{ pageSize: 15, showSizeChanger: false }}
        scroll={{ x: 1240 }}
        columns={columns}
      />

      {/* 新增/编辑弹窗（含别名管理：可增删 AI 自动学习项） */}
      <Modal
        open={editing !== undefined}
        title={editing ? `编辑企业：${editing.name}` : '新增关注企业'}
        onCancel={() => setEditing(undefined)}
        onOk={submitEdit}
        okText="保存"
        cancelText="取消"
        width={560}
        destroyOnClose
      >
        <Form form={form} layout="vertical">
          <Form.Item
            name="name"
            label="企业名称"
            rules={[{ required: true, message: '请输入企业名称' }, { max: 64, message: '名称不超过 64 字' }]}
          >
            <Input placeholder="如：阳光电源" />
          </Form.Item>
          <Form.Item name="logoUrl" label="Logo 地址（可空，空则显示首字母色块）">
            <Input placeholder="https://..." />
          </Form.Item>
          <Space size={16} style={{ display: 'flex' }}>
            <Form.Item name="isKey" label="重点对标">
              <Select
                style={{ width: 90 }}
                options={[{ value: true, label: '是' }, { value: false, label: '否' }]}
              />
            </Form.Item>
            <Form.Item name="status" label="跟踪状态">
              <Select
                style={{ width: 120 }}
                options={[
                  { value: 'ACTIVE', label: '跟踪中' },
                  { value: 'PAUSED', label: '暂停跟踪' },
                ]}
              />
            </Form.Item>
          </Space>
          <Form.Item name="segments" label="覆盖细分市场">
            <Select mode="multiple" placeholder="大储 / 工商储 / 户储" options={SEGMENT_OPTIONS.map((v) => ({ value: v, label: v }))} />
          </Form.Item>
          <Form.Item
            name="aliases"
            label="别名/简称（含 AI 自动学习项，可增删；上限 10 个）"
            tooltip="别名用于 AI 抽取时从正文识别该企业（如 CATL→宁德时代）"
          >
            <Select mode="tags" placeholder="输入后回车添加" tokenSeparators={[',', '、']} />
          </Form.Item>
          <Form.Item name="note" label="关注理由备注">
            <Input.TextArea rows={2} placeholder="如：欧洲工商储重点对标 / 区域名单重点品牌" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 批量导入弹窗（文本粘贴幂等） */}
      <Modal
        open={importOpen}
        title="批量导入关注企业"
        onCancel={() => setImportOpen(false)}
        onOk={submitImport}
        okText="导入"
        cancelText="取消"
        confirmLoading={importing}
        width={640}
        destroyOnClose
      >
        <p className="cp-empty-note" style={{ marginTop: 0 }}>{IMPORT_HINT}</p>
        <Input.TextArea
          rows={10}
          value={importText}
          onChange={(e) => setImportText(e.target.value)}
          placeholder={'沃泰|工商储\n华为|大储/工商储|华为数字能源、HUAWEI\n科士达|工商储'}
        />
      </Modal>
    </Drawer>
  );
}
