"""排期 #22 单元测试：采集监控与健康度（状态持久化 / 健康判定 / 重试清单 / 只读端点）。

用 tmp_path 作状态目录，不触碰真实的 var/ 目录，也不发网络请求（告警未启用时安全 no-op）。
"""
from fastapi.testclient import TestClient

import api.trigger as trigger_module
from core import monitor


def _healthy(source='CN-01'):
    return {'source_code': source, 'fetched': 10, 'published': 10, 'failed': 0}


def test_record_run_healthy(tmp_path):
    entry = monitor.record_run(_healthy(), state_dir=tmp_path)
    assert entry['last_status'] == 'healthy'
    assert entry['total_runs'] == 1
    assert entry['consecutive_failures'] == 0
    assert entry['last_success_at']


def test_record_run_failed_on_fatal_and_accumulates(tmp_path):
    summary = {'source_code': 'CN-01', 'fetched': 0, 'published': 0, 'failed': 1,
               'errors': [{'stage': 'fetch_list', 'error': 'timeout'}]}
    entry = monitor.record_run(summary, state_dir=tmp_path)
    assert entry['last_status'] == 'failed'
    assert entry['consecutive_failures'] == 1
    assert entry['last_error'] and 'fetch_list' in entry['last_error']

    entry2 = monitor.record_run(summary, state_dir=tmp_path)   # 连续第二次失败
    assert entry2['consecutive_failures'] == 2
    assert entry2['total_runs'] == 2


def test_record_run_degraded_on_partial(tmp_path):
    entry = monitor.record_run({'source_code': 'CN-02', 'fetched': 10,
                                'published': 9, 'failed': 1}, state_dir=tmp_path)
    assert entry['last_status'] == 'degraded'


def test_zero_yield_after_history_is_degraded(tmp_path):
    """历史有产出、本次零产出 → degraded（疑似异常）"""
    monitor.record_run(_healthy('CN-03'), state_dir=tmp_path)
    entry = monitor.record_run({'source_code': 'CN-03', 'fetched': 0,
                                'published': 0, 'failed': 0}, state_dir=tmp_path)
    assert entry['last_status'] == 'degraded'


def test_all_failed_batch_is_failed(tmp_path):
    entry = monitor.record_run({'source_code': 'CN-04', 'fetched': 5,
                                'published': 0, 'failed': 5}, state_dir=tmp_path)
    assert entry['last_status'] == 'failed'


def test_dashboard_totals(tmp_path):
    monitor.record_run(_healthy('CN-01'), state_dir=tmp_path)
    monitor.record_run({'source_code': 'CN-02', 'fetched': 10, 'published': 9,
                        'failed': 1}, state_dir=tmp_path)
    monitor.record_run({'source_code': 'CN-03', 'fetched': 0, 'published': 0, 'failed': 1,
                        'errors': [{'stage': 'ingest', 'error': 'boom'}]}, state_dir=tmp_path)
    board = monitor.dashboard(state_dir=tmp_path)
    assert board['totals'] == {'sources': 3, 'healthy': 1, 'degraded': 1, 'failed': 1}
    codes = {s['source_code'] for s in board['sources']}
    assert codes == {'CN-01', 'CN-02', 'CN-03'}


def test_retry_plan_lists_failed_and_degraded(tmp_path):
    monitor.record_run(_healthy('CN-01'), state_dir=tmp_path)
    monitor.record_run({'source_code': 'CN-02', 'fetched': 10, 'published': 9,
                        'failed': 1}, state_dir=tmp_path)
    monitor.record_run({'source_code': 'CN-03', 'fetched': 0, 'published': 0, 'failed': 1,
                        'errors': [{'stage': 'fetch_list', 'error': 'timeout'}]}, state_dir=tmp_path)
    plan = monitor.retry_plan(state_dir=tmp_path)
    assert plan['count'] == 2
    codes = {p['source_code'] for p in plan['pending']}
    assert codes == {'CN-02', 'CN-03'}
    pending = {p['source_code']: p for p in plan['pending']}
    assert pending['CN-03']['trigger_endpoint'] == '/internal/trigger/CN-03'


# ---------- 只读端点 ----------

def test_dashboard_endpoint_returns_200():
    resp = TestClient(trigger_module.app).get('/internal/health/dashboard')
    assert resp.status_code == 200
    body = resp.json()
    assert 'totals' in body and 'sources' in body and 'generated_at' in body


def test_retry_plan_endpoint_returns_200():
    resp = TestClient(trigger_module.app).get('/internal/retry/plan')
    assert resp.status_code == 200
    body = resp.json()
    assert 'pending' in body and 'count' in body
