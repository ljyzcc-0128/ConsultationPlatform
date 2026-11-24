/** 真实后端接口类型（Java ums-main 8080）：管理后台 + AI 问答仍走后端接口 */

export interface Source {
  sourceId: string;
  sourceName: string;
  region: string;
  sourceType: string;
  entryUrl: string;
  crawlEnabled: boolean;
  crawlFrequency: string;
  priority: string;
  /** 信源可信度排级（人工维护）：1=最高/2=常规/3=低 */
  credibilityTier: number;
  language: string;
  category: string | null; // JSON 字符串
  lastCrawlTime: string | null;
  crawlStatus: string;
  remark: string | null;
}

export interface SourceUpdateBody {
  crawlEnabled?: boolean;
  crawlFrequency?: string;
  priority?: string;
  credibilityTier?: number;
  sourceName?: string;
  remark?: string;
}

export interface AuditLog {
  logId: number;
  operator: string;
  action: string;
  objectType: string;
  objectId: string;
  detail: string | null;
  createdAt: string;
}

export interface SchedulerSourceStatus {
  sourceId: string;
  crawlEnabled: boolean;
  crawlFrequency: string;
  frequencyValid: boolean;
  intervalHours: number;
  lastCrawlTime: string | null;
  crawlStatus: string;
  due: boolean;
}

export interface SchedulerStatus {
  triggerLimit: number;
  dueCount: number;
  sources: SchedulerSourceStatus[];
}

export interface CrawlerLog {
  id: number;
  taskId: string;
  sourceCode: string;
  sourceName: string | null;
  triggerType: string | null;
  status: 'SUCCESS' | 'PARTIAL' | 'FAILED';
  fetched: number;
  published: number;
  failed: number;
  /** 失败明细 JSON 数组字符串（["stage: error"]） */
  errors: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
}

export const AUDIT_ACTION_TEXT: Record<string, string> = {
  SOURCE_CREATE: '新增信源',
  SOURCE_UPDATE: '信源配置更新',
  SOURCE_TRIGGER: '手动触发采集',
  DLQ_REQUEUE: '死信消息重新入队',
  DLQ_PURGE: '死信队列清空',
  USER_CREATE: '创建用户',
  USER_UPDATE: '更新用户',
  USER_DELETE: '删除用户',
  PUSH_TOGGLE: '推送任务启停',
};

// ---------- 用户 / 推送 ----------

export type Role = 'USER' | 'ADMIN';
export type UserStatus = 'ACTIVE' | 'DISABLED';
export type Frequency = 'INSTANT' | 'DAILY' | 'WEEKLY';
export type Channel = 'IN_APP' | 'EMAIL' | 'WECHAT';
export type PushTaskStatus = 'RUNNING' | 'PAUSED' | 'FINISHED';

export interface AdminUser {
  id: string;
  username: string;
  displayName: string;
  email: string | null;
  roles: Role[];
  status: UserStatus;
  provider: string;
  /** 部门编码（IAM ORG_SN） */
  department: string | null;
  /** 部门名称（IAM ORG_NAME） */
  departmentName: string | null;
  createdAt: string;
}

export interface PushTask {
  id: string;
  name: string;
  target: string | null;
  channel: Channel;
  frequency: Frequency;
  status: PushTaskStatus;
  lastSentAt: string | null;
  stats: { sent: number; delivered: number; clicked: number };
  trend: Array<{ date: string; sent: number; clicked: number }>;
}

/** 枚举码 → 中文标签（DB/API 用英文码，前端展示翻译） */
export const FREQUENCY_TEXT: Record<Frequency, string> = {
  INSTANT: '实时',
  DAILY: '日报',
  WEEKLY: '周报',
};

export const CHANNEL_TEXT: Record<Channel, string> = {
  IN_APP: '站内',
  EMAIL: '邮件',
  WECHAT: '企业微信',
};

// ---------- AI 智能问答（POST /v1/qa/ask） ----------

export interface QaReference {
  articleId: string;
  title: string;
  sourceName: string;
  originalUrl: string | null;
  publishDate: string | null;
}

export interface QaAnswer {
  answer: string;
  mode: 'NEWS' | 'PLATFORM';
  references: QaReference[];
  provider: string;
  model: string;
}

// ---------- 采集任务记录 ----------

export interface CrawlTaskRecord {
  taskId: string;
  sourceId: string;
  sourceName: string;
  triggerType: 'MANUAL' | 'SCHEDULED';
  startedAt: string;
  finishedAt: string;
  fetched: number;
  published: number;
  failed: number;
  status: 'SUCCESS' | 'PARTIAL' | 'FAILED';
}

// ---------- 信源新增请求体 ----------

export interface SourceCreateBody {
  sourceId: string;
  sourceName: string;
  region?: string;
  sourceType?: string;
  entryUrl: string;
  language: string;
  crawlEnabled?: boolean;
  crawlFrequency?: string;
  priority?: string;
  credibilityTier?: number;
  pagination?: boolean;
  fetchDetail?: boolean;
  dateFilter?: boolean;
  category?: string;
  remark?: string;
}

// ---------- XXL-JOB 定时任务（管理后台维护列表） ----------

export interface XxlJobInfo {
  id: number;
  jobGroup: number;
  jobDesc: string;
  scheduleType: string;
  scheduleConf: string;
  executorRouteStrategy: string;
  executorHandler: string;
  executorParam: string;
  misfireStrategy: string;
  executorBlockStrategy: string;
  author: string;
  alarmEmail: string;
  /** 0 停止 / 1 运行 */
  triggerStatus: number;
  /** 毫秒时间戳，0 表示从未触发/未排程 */
  triggerLastTime: number;
  triggerNextTime: number;
  createTime: number;
  updateTime: number;
}

export interface XxlJobPage {
  total: number;
  list: XxlJobInfo[];
}

/** 任务新增/编辑请求体（未填字段由后端给调度中心默认值） */
export interface XxlJobUpsertBody {
  jobDesc: string;
  scheduleType: string;
  scheduleConf: string;
  executorHandler: string;
  executorParam?: string;
  author?: string;
  alarmEmail?: string;
  misfireStrategy?: string;
  executorRouteStrategy?: string;
  executorBlockStrategy?: string;
}
