"""供应链采集消息构造（放弃 MQ 后消息体改为 HTTP 直推 Java /internal/ingest，
字段契约与原 supplychain.*.fetched 消息保持一致）。"""
import logging
from dataclasses import dataclass, field

log = logging.getLogger(__name__)

SCHEMA_VERSION = '1.0'


def _entry_dict(e) -> dict:
    """WbillEntry → 消息 entries 元素（总量嵌套 total，对齐 Java 侧 GfexWbillMessage.Entry）"""
    return {
        'variety': e.variety,
        'variety_name': e.variety_name,
        'trade_date': e.trade_date,
        'total': {'last_qty': e.last_qty, 'qty': e.qty, 'diff': e.diff},
        'warehouses': e.warehouses,
    }


@dataclass
class QuoteEntry:
    """一条外部行情/库存/排产指标点（SMM/卓创消息 entries 元素，对齐 Java 侧 QuoteMessage.Entry）"""
    metric: str            # 指标编码（即 Java 侧 series code，如 smm-cu-spot / sci99-n2-eastchina）
    metric_name: str       # 指标中文名（SMM 电解铜现货均价）
    period: str            # 发布周期 daily/weekly/monthly
    data_date: str         # 数据日期 yyyy-MM-dd（周期指标取区间截止日）
    value: float | None    # 指标值（抓取失败/未解析出为 None）
    unit: str              # 单位（元/吨、万吨、吨）
    region: str = ''       # 适用区域（华东等，全国性指标留空）
    subject: str = ''      # 明细主体（同指标细分市场，如卓创华东各省市行；无细分留空）
    raw: dict = field(default_factory=dict)  # 接口原始行（Java 侧归档排查用）


def _quote_entry_dict(e: QuoteEntry) -> dict:
    """QuoteEntry → 消息 entries 元素（对齐 Java 侧 QuoteMessage.Entry）"""
    return {
        'metric': e.metric,
        'metric_name': e.metric_name,
        'period': e.period,
        'data_date': e.data_date,
        'subject': e.subject,
        'value': e.value,
        'unit': e.unit,
        'region': e.region,
        'raw': e.raw,
    }


def build_message(task_id: str, entries: list, errors: list,
                  trigger_type: str, started_at: str, finished_at: str) -> dict:
    """构造广期所仓单任务消息体：一次触发一条消息，entries 含全部品种数据；
    全品种失败也推送（entries 可为空），保证 Java 侧能落采集任务日志。"""
    return {
        'kind': 'wbill',
        'schema_version': SCHEMA_VERSION,
        'event': 'supplychain.wbill.fetched',
        'task_id': task_id,
        'fetched_at': finished_at,
        'source_name': '广期所',
        'trigger_type': trigger_type,
        'started_at': started_at,
        'finished_at': finished_at,
        'fetched': len(entries),
        'failed': len(errors),
        'errors': errors,
        'entries': [_entry_dict(e) for e in entries],
    }


def build_quote_message(kind: str, event: str, source_name: str, task_id: str, entries: list,
                        errors: list, trigger_type: str, started_at: str, finished_at: str,
                        commentary: dict | None = None) -> dict:
    """构造 SMM/卓创任务级消息体：一次触发一条消息，entries 含全部指标点；
    全指标失败也推送（entries 可为空），保证 Java 侧能落采集任务日志。
    commentary 为文章级文本（点评/关键因素/趋势预判，仅卓创有），可选。"""
    message = {
        'kind': kind,
        'schema_version': SCHEMA_VERSION,
        'event': event,
        'task_id': task_id,
        'fetched_at': finished_at,
        'source_name': source_name,
        'trigger_type': trigger_type,
        'started_at': started_at,
        'finished_at': finished_at,
        'fetched': len(entries),
        'failed': len(errors),
        'errors': errors,
        'entries': [_quote_entry_dict(e) for e in entries],
    }
    if commentary:
        message['commentary'] = commentary
    return message
