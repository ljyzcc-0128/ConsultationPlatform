"""市场指标采集消息构造单测（契约字段与 Java 侧 MarketMetricMessage.Entry 对齐）。"""
from market_metric import (KIND, build_market_metric_message, market_metric_entry)

# Java 侧 MarketMetricMessage.Entry 的字段契约（新增/删除字段需同步两端）
ENTRY_KEYS = {'region', 'segment', 'metric_code', 'period', 'value', 'unit',
              'direction', 'is_forecast', 'source_code', 'source_url'}


def test_entry_keys_match_contract():
    e = market_metric_entry('installed_gwh', '2024', 12.5, 'GWh', 'INT-11',
                            region='中国', source_url='https://example.org/data')
    assert set(e.keys()) == ENTRY_KEYS
    assert e['metric_code'] == 'installed_gwh'
    assert e['unit'] == 'GWh'
    assert e['region'] == '中国'


def test_entry_defaults():
    e = market_metric_entry('forecast_gwh', '2025', 30.0, 'GWh', 'P-09', is_forecast=True)
    assert e['region'] == 'global'      # 全球默认 global
    assert e['segment'] == ''           # 全市场口径留空
    assert e['direction'] == ''
    assert e['is_forecast'] is True
    assert e['source_url'] == ''


def test_build_message_shape():
    entries = [market_metric_entry('installed_gwh', '2024', 10.0, 'GWh', 'INT-11')]
    msg = build_market_metric_message('task-1', entries, [], 'SCHEDULED',
                                      '2026-12-11T01:00:00Z', '2026-12-11T01:00:05Z', source_name='IRENA')
    assert msg['kind'] == KIND == 'market_metric'
    assert msg['event'] == 'analysis.market_metric.fetched'
    assert msg['task_id'] == 'task-1'
    assert msg['fetched'] == 1 and msg['failed'] == 0
    assert msg['entries'] == entries


def test_build_message_empty_entries_allowed():
    """抓取失败（无指标点）也推送，保证 Java 侧落 FAILED 采集日志。"""
    msg = build_market_metric_message('task-2', [], ['IRENA: timeout'], 'SCHEDULED',
                                      '2026-12-11T01:00:00Z', '2026-12-11T01:00:05Z')
    assert msg['entries'] == []
    assert msg['failed'] == 1
