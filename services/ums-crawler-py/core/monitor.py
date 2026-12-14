"""采集监控与健康度（排期 #22：失败告警 / 次日重试 / 看板）。

- **运行状态持久化**：每次 `run_source` 结束，把每源最近一次结果写入
  `{state_dir}/crawl_state.json`（单实例部署，进程级文件，原子写）；
- **失败告警**：列表失败 / 推送失败，或失败占比超阈值时经 `core.alert` 发钉钉告警；
- **健康看板**：只读聚合每源健康度（healthy/degraded/failed）与总体统计；
- **次日重试清单**：只读列出失败 / 疑似异常（历史有产出本次零产出）的源，
  供 Java/XXL-JOB 次日重跑（全平台仍只有一套调度，本模块只出清单不自行调度）。

持久化失败静默降级（只记日志），绝不影响采集主流程。
"""
import json
import logging
import os
from datetime import datetime, timezone
from pathlib import Path

from core import alert
from settings import CRAWLER_STATE_DIR

log = logging.getLogger(__name__)

_STATE_FILE = 'crawl_state.json'
# 失败占比告警阈值（failed/fetched ≥ 该值即告警；仅当 fetched>0）
_FAIL_ALERT_RATIO = float(os.environ.get('CRAWL_FAIL_ALERT_RATIO', '0.5'))


def _now() -> str:
    return datetime.now(timezone.utc).isoformat().replace('+00:00', 'Z')


def _state_path(state_dir=None) -> Path:
    return Path(state_dir or CRAWLER_STATE_DIR) / _STATE_FILE


def _read_state(state_dir=None) -> dict:
    path = _state_path(state_dir)
    try:
        with open(path, encoding='utf-8') as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except FileNotFoundError:
        return {}
    except Exception as exc:  # 损坏/不可读 → 降级为空
        log.warning('[monitor] 运行状态读取失败 %s: %s', path, exc)
        return {}


def _write_state(state: dict, state_dir=None) -> None:
    path = _state_path(state_dir)
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix('.tmp')
        with open(tmp, 'w', encoding='utf-8') as f:
            json.dump(state, f, ensure_ascii=False, indent=2)
        os.replace(tmp, path)          # 原子替换，避免半写坏文件
    except Exception as exc:
        log.warning('[monitor] 运行状态写入失败 %s: %s', path, exc)


def _status(summary: dict, prev: dict) -> str:
    """根据本次汇总与历史，判定健康度 healthy / degraded / failed。"""
    fetched = int(summary.get('fetched') or 0)
    published = int(summary.get('published') or 0)
    failed = int(summary.get('failed') or 0)
    fatal = any((e or {}).get('stage') in ('fetch_list', 'ingest')
                for e in (summary.get('errors') or []))
    if fatal or (fetched > 0 and published == 0 and failed >= fetched):
        return 'failed'
    if failed > 0:
        return 'degraded'
    if fetched == 0 and int(prev.get('last_yield') or 0) > 0:
        return 'degraded'           # 历史有产出、本次零产出 → 疑似异常
    return 'healthy'


def _should_alert(status: str, summary: dict) -> bool:
    if status == 'failed':
        return True
    fetched = int(summary.get('fetched') or 0)
    failed = int(summary.get('failed') or 0)
    return status == 'degraded' and fetched > 0 and failed / fetched >= _FAIL_ALERT_RATIO


def _first_error(summary: dict) -> str:
    errors = summary.get('errors') or []
    if not errors:
        return ''
    e = errors[0] or {}
    stage = e.get('stage') or e.get('url') or '-'
    return f'{stage}: {e.get("error", "")}'[:200]


def record_run(summary: dict, state_dir=None) -> dict:
    """记录一次运行结果到状态文件，必要时发失败告警；返回该源状态记录。"""
    source = str(summary.get('source_code') or 'UNKNOWN')
    state = _read_state(state_dir)
    prev = state.get(source, {}) or {}
    status = _status(summary, prev)
    fetched = int(summary.get('fetched') or 0)

    entry = {
        'last_run_at': _now(),
        'last_status': status,
        'fetched': fetched,
        'published': int(summary.get('published') or 0),
        'failed': int(summary.get('failed') or 0),
        'filtered': int(summary.get('filtered') or 0),
        'duplicates': int(summary.get('duplicates') or 0),
        'trigger_type': summary.get('trigger_type') or 'MANUAL',
        'consecutive_failures': int(prev.get('consecutive_failures') or 0) + 1
        if status == 'failed' else 0,
        'total_runs': int(prev.get('total_runs') or 0) + 1,
        'last_error': _first_error(summary) or None,
        # 最近一次有产出的条数（用于识别「历史有产出本次零产出」异常）
        'last_yield': fetched if fetched > 0 else int(prev.get('last_yield') or 0),
        'last_success_at': _now() if status == 'healthy'
        else prev.get('last_success_at'),
    }
    state[source] = entry
    _write_state(state, state_dir)

    if _should_alert(status, summary):
        kind = '失败' if status == 'failed' else '部分失败'
        alert.alert_crawl_failure(
            source=source,
            reason=f'采集{kind}（status={status}）',
            detail=f'fetched={fetched} published={entry["published"]} '
                   f'failed={entry["failed"]} 错误={entry["last_error"] or "-"}',
            hint='请核查该信源选择器/登录态/网络；次日重试清单见 GET /internal/retry/plan',
        )
    return entry


def dashboard(state_dir=None) -> dict:
    """只读健康看板：每源最近运行状态 + 总体统计。"""
    state = _read_state(state_dir)
    sources = []
    totals = {'sources': len(state), 'healthy': 0, 'degraded': 0, 'failed': 0}
    for code, s in sorted(state.items()):
        status = s.get('last_status') or 'unknown'
        if status in totals:
            totals[status] += 1
        sources.append({
            'source_code': code,
            'status': status,
            'last_run_at': s.get('last_run_at'),
            'fetched': s.get('fetched'),
            'published': s.get('published'),
            'failed': s.get('failed'),
            'filtered': s.get('filtered'),
            'duplicates': s.get('duplicates'),
            'consecutive_failures': s.get('consecutive_failures'),
            'last_error': s.get('last_error'),
        })
    return {'generated_at': _now(), 'totals': totals, 'sources': sources}


def retry_plan(state_dir=None) -> dict:
    """次日重试清单：只读列出需要重跑的源（failed / 疑似异常），供调度消费。"""
    state = _read_state(state_dir)
    pending = []
    for code, s in sorted(state.items()):
        status = s.get('last_status')
        if status == 'failed':
            reason = f'上次采集失败（连续 {s.get("consecutive_failures") or 0} 次）'
        elif status == 'degraded':
            reason = '上次采集降级（部分失败或历史有产出本次零产出）'
        else:
            continue
        pending.append({
            'source_code': code,
            'status': status,
            'reason': reason,
            'last_run_at': s.get('last_run_at'),
            'last_error': s.get('last_error'),
            'trigger_endpoint': f'/internal/trigger/{code}',
        })
    return {'generated_at': _now(), 'pending': pending, 'count': len(pending)}
