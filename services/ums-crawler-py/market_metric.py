"""分析中心市场指标（cp_market_metric）采集消息构造（采集通道 Python 侧）。

契约冻结：分析中心_爬虫结果契约_v1.0.md §2.3 r_market_metric
（region/segment 与后端 normalizeRegion、前端 SEGMENTS 全局同口径）。
推送：沿用统一通道 ingest_client.push_ingest → POST /internal/ingest（kind=market_metric），
Java 侧按唯一键幂等 upsert。数据生产者（IRENA/SPE/S&P 等连接器）后续接入，本模块只负责消息体构造。
"""
import logging

log = logging.getLogger(__name__)

SCHEMA_VERSION = '1.0'
KIND = 'market_metric'
EVENT = 'analysis.market_metric.fetched'

# 契约枚举（冻结，与 Java 侧门禁一致）
METRIC_CODES = ('installed_gwh', 'price_usd_kwh', 'forecast_gwh')
UNITS = ('GWh', 'USD_per_kWh')


def market_metric_entry(metric_code: str, period: str, value: float | None, unit: str, source_code: str,
                        region: str = 'global', segment: str = '', direction: str = '',
                        is_forecast: bool = False, source_url: str = '') -> dict:
    """构造一条市场指标（对齐 Java 侧 MarketMetricMessage.Entry）。

    metric_code: installed_gwh 新增装机 / price_usd_kwh 价格 / forecast_gwh 预测装机
    period:      YYYY（年度）或 YYYY-MM（月度）
    region:      区域（中国/美国/欧洲/亚太/中东非/拉美/其他；全球用 global）
    segment:     细分（大储/工商储/户储；全市场口径留空）
    """
    return {
        'region': region,
        'segment': segment,
        'metric_code': metric_code,
        'period': period,
        'value': value,
        'unit': unit,
        'direction': direction,
        'is_forecast': is_forecast,
        'source_code': source_code,
        'source_url': source_url,
    }


def build_market_metric_message(task_id: str, entries: list, errors: list, trigger_type: str,
                                started_at: str, finished_at: str, source_name: str = '市场指标') -> dict:
    """构造市场指标任务级消息体：一次触发一条，entries 含全部指标点；
    全指标失败也推送（entries 可为空），保证 Java 侧能落采集日志。"""
    return {
        'kind': KIND,
        'schema_version': SCHEMA_VERSION,
        'event': EVENT,
        'task_id': task_id,
        'fetched_at': finished_at,
        'source_name': source_name,
        'trigger_type': trigger_type,
        'started_at': started_at,
        'finished_at': finished_at,
        'fetched': len(entries),
        'failed': len(errors),
        'errors': errors,
        'entries': entries,
    }
