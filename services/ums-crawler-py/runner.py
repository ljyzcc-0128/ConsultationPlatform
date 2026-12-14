"""触发执行编排：加载信源配置 → 连接器抓取 → HTTP 推送 Java 入库 → 汇总结果"""
import logging
import uuid
from datetime import datetime, timezone
from pathlib import Path

import httpx
import yaml

from connectors.registry import build_connector
from core import monitor
from core.dedup import dedup_items, dedup_refs
from ingest_client import push_ingest
from parsing.date_parser import in_date_range
from settings import (DEFAULT_REQUEST_INTERVAL_SEC, INTERNAL_API_BASE_URL, RANGE_MAX_PAGES,
                      SELECTORS_DIR)

log = logging.getLogger(__name__)


def load_selector_config(source_code: str) -> dict:
    """本地 YAML 选择器配置（手册第三节：选择器配置用 YAML 独立文件，不写死在代码里）。
    文件名形如 cn_01_escn.yaml，按 source_code 前缀匹配。"""
    base = source_code.lower().replace('-', '_')
    path = Path(SELECTORS_DIR) / f'{base}.yaml'
    if not path.exists():
        matches = sorted(Path(SELECTORS_DIR).glob(f'{base}_*.yaml'))
        if not matches:
            raise FileNotFoundError(f'未找到信源选择器配置: {path}')
        path = matches[0]
    with open(path, encoding='utf-8') as f:
        cfg = yaml.safe_load(f)
    cfg.setdefault('source_code', source_code)
    return cfg


async def fetch_source_config(source_code: str) -> dict:
    """信源配置获取：优先 Java 主服务内部接口（手册第一节），失败回退本地 YAML"""
    if INTERNAL_API_BASE_URL:
        try:
            async with httpx.AsyncClient(timeout=10) as client:
                resp = await client.get(f'{INTERNAL_API_BASE_URL}/internal/sources/{source_code}')
                resp.raise_for_status()
                remote = resp.json()
                cfg = load_selector_config(source_code)  # 选择器仍在本地 YAML，远端配置合并覆盖
                cfg.update({k: v for k, v in remote.items() if v is not None})
                return cfg
        except Exception as exc:
            log.warning('内部接口获取信源配置失败(%s)，回退本地 YAML: %s', INTERNAL_API_BASE_URL, exc)
    return load_selector_config(source_code)


def _iso(dt: datetime | None) -> str | None:
    """datetime → UTC ISO 8601（缺失为 None；对齐数据文档 News Object 口径）"""
    return dt.astimezone(timezone.utc).isoformat().replace('+00:00', 'Z') if dt else None


def _item_dict(draft) -> dict:
    """RawItemDraft → 推送 payload 的 item 元素（对齐 Java 侧 RawItemFetchedMessage.Item）：
    publish_time 缺失为 null；时间为 UTC ISO 8601；original_url 已归一化；
    tables/attachments 为 §8.3.2 契约扩展的结构化独立字段（无则 null，避免空数组落库）"""
    return {
        'source_code': draft.source_code,
        'title': draft.title,
        'body': draft.body,
        'author': draft.author,
        'publish_time': _iso(draft.publish_time),
        'original_url': draft.original_url,
        'language': draft.language,
        'tables': draft.tables or None,
        'attachments': draft.attachments or None,
    }


async def run_source(source_code: str, since: datetime | None = None,
                     until: datetime | None = None, limit: int | None = None,
                     max_pages: int | None = None) -> dict:
    """执行一次采集：抓取完成后整体推送 Java /internal/ingest（3 次重试，重推幂等）；
    返回 {fetched, published, failed, errors, filtered} 汇总（对应 SRC-004 字段口径）"""
    task_id = uuid.uuid4().hex
    started = datetime.now(timezone.utc)
    cfg = await fetch_source_config(source_code)
    cfg.setdefault('request_interval_sec', DEFAULT_REQUEST_INTERVAL_SEC)
    # 区间抓取需要更深翻页：显式 max_pages 优先；否则 since/until 非空时取
    # max(现有 max_pages, RANGE_MAX_PAGES)，避免反而变浅
    if max_pages is not None:
        cfg['max_pages'] = max_pages
    elif since is not None or until is not None:
        cfg['max_pages'] = max(cfg.get('max_pages', 1), RANGE_MAX_PAGES)
    connector = build_connector(cfg)

    errors: list[dict] = []
    items: list[dict] = []
    refs: list = []
    filtered = 0
    duplicates = 0
    try:
        refs = await connector.fetch_list(cfg, since, until)
        refs, dup_refs = dedup_refs(refs)   # #21 页内去重：列表重复链接先剔重，避免重复抓详情
        duplicates += dup_refs
        if limit:
            refs = refs[:limit]
        for ref in refs:
            try:
                draft = await connector.fetch_detail(ref)
                # 详情页发布时间落在区间外则过滤（None 视为满足），不入 items
                if not in_date_range(draft.publish_time, since, until):
                    filtered += 1
                    continue
                draft.task_id = task_id
                items.append(_item_dict(draft))
            except Exception as exc:
                errors.append({'url': ref.detail_url, 'error': str(exc)[:300]})
                log.warning('[%s] 详情抓取失败 %s: %s', source_code, ref.detail_url, exc)
    except Exception as exc:
        errors.append({'stage': 'fetch_list', 'error': str(exc)[:300]})
        log.exception('[%s] 列表抓取失败', source_code)

    # 整批推送 Java 入库（空批次也推送，保证 Java 侧落 cp_crawler_log 采集日志）
    items, dup_items = dedup_items(items)   # #21 页内去重：同一文章多 URL 归一后仅留首条
    duplicates += dup_items
    finished = datetime.now(timezone.utc)
    payload = {
        'kind': 'news',
        'schema_version': '1.0',
        'event': 'raw.item.fetched',
        'task_id': task_id,
        'source_code': source_code,
        'fetched_at': _iso(finished),
        'trigger_type': 'MANUAL',
        'started_at': _iso(started),
        'finished_at': _iso(finished),
        'fetched': len(refs),
        'failed': len(errors),
        'errors': errors[:50],
        'items': items,
    }
    published = 0
    try:
        result = await push_ingest(payload)
        published = int(result.get('ingested', 0)) if result else len(items)
    except Exception as exc:
        errors.append({'stage': 'ingest', 'error': str(exc)[:300]})
        log.exception('[%s] 采集结果推送 Java 失败 task_id=%s', source_code, task_id)

    summary = {
        'task_id': task_id,
        'source_code': source_code,
        'trigger_type': 'MANUAL',
        'started_at': _iso(started),
        'finished_at': _iso(finished),
        'fetched': len(refs),
        'published': published,
        'failed': len(errors),
        'filtered': filtered,
        'duplicates': duplicates,
        'errors': errors[:20],
        'mode': 'http' if INTERNAL_API_BASE_URL else 'stdout',
    }
    log.info('[%s] 采集完成: %s', source_code, summary)
    try:                                    # #22 记录运行状态并触发失败告警（失败不影响返回）
        monitor.record_run(summary)
    except Exception:
        log.exception('[%s] 记录采集监控状态失败', source_code)
    return summary
