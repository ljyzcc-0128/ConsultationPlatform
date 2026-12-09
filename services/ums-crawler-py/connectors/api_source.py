"""ApiConnector：对接有开放 API 的数据源（ADR-07 四类实现之一）

支持两类列表形态：
- GET JSON：api_url + list_query 拼查询串（默认，向后兼容既有 API 信源）；
- POST JSON：http_method=POST 时以 x-www-form-urlencoded 表单体提交 list_query
  （CN-13 GGZY getTradList / CN-14 巨潮 hisAnnouncement/query）。

详情解析复用 WebPageConnector：HTML 详情按选择器解析、PDF 详情（如巨潮 adjunctUrl 的 PDF）
走 pypdf 抽取，避免重复实现；如需把列表给的外壳页换成正文页（CN-13 /a/→/b/），
用 detail_url_replaces 做 URL 变换。
"""
import logging
import re
from dataclasses import replace
from datetime import datetime, timezone
from urllib.parse import urlencode

import httpx
from aiolimiter import AsyncLimiter
from tenacity import retry, stop_after_attempt, wait_exponential

from parsing.date_parser import parse_publish_time
from parsing.url_utils import normalize_url
from .base import Connector, ItemRef, RawItemDraft
from .web_page import WebPageConnector

log = logging.getLogger(__name__)

_TAG_RE = re.compile(r'<[^>]+>')


def _dig(obj, dotted_path: str):
    """按 a.b.c 点路径取嵌套 JSON 字段"""
    for key in dotted_path.split('.'):
        if not isinstance(obj, dict) or key not in obj:
            return None
        obj = obj[key]
    return obj


def _pick(obj: dict, dotted_path: str | None):
    if not dotted_path:
        return None
    return _dig(obj, dotted_path) if obj else None


class ApiConnector(Connector):
    """通用 JSON API 连接器：列表接口 + 字段映射；详情交由 WebPageConnector 解析（HTML/PDF）"""

    def __init__(self, selector_config: dict):
        self.cfg = selector_config
        self.limiter = AsyncLimiter(1, self.cfg.get('request_interval_sec', 2))
        # 惰性构造的详情解析器：API 只负责列表，详情（HTML 选择器 / PDF 抽取）复用网页连接器
        self._web: WebPageConnector | None = None

    # ---------- 列表接口 ----------
    @retry(stop=stop_after_attempt(3), wait=wait_exponential(multiplier=1, min=2, max=10))
    async def _request_json(self, client: httpx.AsyncClient, url: str, payload: dict) -> dict:
        headers = self.cfg.get('headers') or {}
        timeout = self.cfg.get('request_timeout_sec', 20)
        method = (self.cfg.get('http_method') or 'GET').upper()
        async with self.limiter:
            if method == 'POST':
                resp = await client.post(url, data=payload, headers=headers, timeout=timeout)
            else:
                query = ('?' + urlencode(payload)) if payload else ''
                resp = await client.get(url + query, headers=headers, timeout=timeout)
            resp.raise_for_status()
            return resp.json()

    def _list_time(self, raw: dict) -> datetime | None:
        """列表条目时间：date_field 指定字段；date_format=epoch_ms 或数值>1e10 按毫秒时间戳解析"""
        value = _pick(raw, self.cfg.get('date_field')) if self.cfg.get('date_field') else None
        if value is None:
            return None
        if self.cfg.get('date_format') == 'epoch_ms' or \
                (isinstance(value, (int, float)) and value > 1e10):
            try:
                # 与 parse_publish_time 口径一致：返回 UTC aware（naive 会导致 in_date_range 比较报错）
                return datetime.fromtimestamp(float(value) / 1000, tz=timezone.utc)
            except (ValueError, OSError, OverflowError):
                return None
        return parse_publish_time(str(value))

    async def fetch_list(self, config: dict, since: datetime | None = None,
                         until: datetime | None = None) -> list[ItemRef]:
        refs: list[ItemRef] = []
        base_url = self.cfg.get('base_url')
        title_field = self.cfg.get('title_field', 'title')
        strip_tags = bool(self.cfg.get('strip_tags'))
        async with httpx.AsyncClient(verify=self.cfg.get('verify_ssl', True)) as client:
            for page in range(1, self.cfg.get('max_pages', 1) + 1):
                payload = dict(self.cfg.get('list_query', {}) or {})
                if self.cfg.get('page_param'):
                    payload[self.cfg['page_param']] = page
                data = await self._request_json(client, self.cfg['api_url'], payload)
                items = _dig(data, self.cfg.get('items_path', ''))
                if not items:
                    break
                for raw in items:
                    url = normalize_url(str(_pick(raw, self.cfg.get('url_field', 'url'))), base=base_url)
                    if not url:
                        continue
                    title = _pick(raw, title_field)
                    if title is not None and strip_tags:
                        title = _TAG_RE.sub('', str(title)).strip()
                    refs.append(ItemRef(
                        source_code=self.cfg['source_code'],
                        detail_url=url,
                        list_title=title,
                        list_publish_time=self._list_time(raw),
                    ))
                if len(refs) >= self.cfg.get('max_items', 200):
                    break
        return refs[:self.cfg.get('max_items', 200)]

    # ---------- 详情 ----------
    def _detail_url(self, url: str) -> str:
        """详情 URL 变换（CN-13：列表给的 /a/ 外壳页 → /b/ 正文页）；
        detail_url_replaces 支持 [["旧片段","新片段"]] 或 [{"from":..,"to":..}]"""
        for pair in (self.cfg.get('detail_url_replaces') or []):
            if isinstance(pair, dict):
                src, dst = pair.get('from'), pair.get('to')
            else:
                src, dst = (pair[0], pair[1]) if len(pair) >= 2 else (None, None)
            if src:
                url = url.replace(src, dst)
        return normalize_url(url)

    def _web_parser(self) -> WebPageConnector:
        if self._web is None:
            self._web = WebPageConnector(self.cfg)
        return self._web

    async def fetch_detail(self, ref: ItemRef) -> RawItemDraft:
        # inline 条目：列表卡片即全部内容（与网页连接器一致）
        if ref.list_body:
            return RawItemDraft(source_code=ref.source_code, title=ref.list_title or '',
                                body=ref.list_body, author=None,
                                publish_time=ref.list_publish_time,
                                original_url=ref.detail_url,
                                language=self.cfg.get('language', 'en'))
        rewritten = replace(ref, detail_url=self._detail_url(ref.detail_url))
        # HTML 详情走选择器、PDF 详情（巨潮 .PDF）走 pypdf —— 均由 WebPageConnector 处理
        draft = await self._web_parser().fetch_detail(rewritten)
        if draft.publish_time is None:  # 详情无日期时回填列表日期（如巨潮公告时间）
            draft.publish_time = ref.list_publish_time
        return draft
