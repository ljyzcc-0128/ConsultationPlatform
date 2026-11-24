"""采集结果 HTTP 推送客户端（放弃 MQ 方案后的替代通道，ADR-11 修订：
爬虫采集完成直接 POST Java /internal/ingest，不再经 RabbitMQ）。

可靠性：3 次重试 + 指数退避；Java 侧入库按唯一键幂等 upsert，重推安全。
INTERNAL_API_BASE_URL 未配置时降级 stdout 模式（本地调试，payload 打印 JSON 行）。
"""
import asyncio
import json
import logging

import httpx

from settings import INTERNAL_API_BASE_URL

log = logging.getLogger(__name__)

RETRY_TIMES = 3


async def push_ingest(payload: dict) -> dict | None:
    """推送采集结果到 Java /internal/ingest。

    返回 Java 响应 dict（含 ingested/failed）；stdout 降级模式返回 None。
    全部重试失败抛 RuntimeError，由调用方计入采集 summary 的 errors。
    """
    if not INTERNAL_API_BASE_URL:
        print(json.dumps(payload, ensure_ascii=False), flush=True)
        return None

    last_exc: Exception | None = None
    for attempt in range(RETRY_TIMES):
        if attempt:
            await asyncio.sleep(2 ** attempt)  # 2s / 4s 退避
        try:
            async with httpx.AsyncClient(timeout=60) as client:
                resp = await client.post(f'{INTERNAL_API_BASE_URL}/internal/ingest', json=payload)
                resp.raise_for_status()
                return resp.json()
        except Exception as exc:
            last_exc = exc
            log.warning('采集结果推送失败（第 %d/%d 次）task_id=%s: %s',
                        attempt + 1, RETRY_TIMES, payload.get('task_id'), exc)
    raise RuntimeError(f'采集结果推送失败（重试 {RETRY_TIMES} 次）: {last_exc}')
