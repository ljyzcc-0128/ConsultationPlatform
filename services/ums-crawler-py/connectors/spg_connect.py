"""SpgConnectConnector：S&P Global Connect 会员内容抓取（研究报告/文章 + 市场数据/预测）。

鉴权与反爬结论（2026-12-08 实测，非对抗）：
- 公开站 www.spglobal.com 走 Akamai Bot Manager（403）；connect.spglobal.com 为会员门户，
  用合法会员账号在本机「有头」浏览器登录一次（Okta，仅需密码）即可通过；
- 登录后 Connect 内部 API（proxy.connect.spglobal.com）可用会话 cookie 直接调用，运行期无需浏览器：
  本连接器读入 storage_state（env UMS_SPG_STATE 指定，默认 ~/.ums-crawler/spg_state.json），
  以 httpx 携带其 cookie 调两个「只读」接口（列表 + 详情），不涉及验证码/挑战绕过。

接口（实测）：
- 列表：POST /search/v2/documents（JSON body: stream/offset/order=ByDate…），按 stream 分页、按 (source,sourceId) 去重；
- 详情：GET /masterviewer-api/v1/Document?source=phoenix&sourceId=<id> → metaData + html + authors + attachments；
- 附件：详情内 PDF 附件经 connect.spglobal.com 302 跳 file CDN 可下载，pypdf 抽取正文并入 body。

会话刷新：本机手动。过期时重跑登录脚本生成新的 storage_state，覆盖 UMS_SPG_STATE 指向的文件。
"""
import json
import logging
import os
import re
import uuid
from datetime import datetime
from pathlib import Path

import httpx
from aiolimiter import AsyncLimiter
from parsel import Selector
from tenacity import retry, stop_after_attempt, wait_exponential

from core.alert import alert_credential
from parsing.date_parser import parse_publish_time
from .base import Connector, ItemRef, RawItemDraft
from .web_page import WebPageConnector, _clean_text

log = logging.getLogger(__name__)

PROXY_BASE = 'https://proxy.connect.spglobal.com'
DOC_BASE = 'https://connect.spglobal.com'
SEARCH_DOCS = '/search/v2/documents'
DOC_DETAIL = '/masterviewer-api/v1/Document'
_DOC_URL_RE = re.compile(r'/document/show/([^/?]+)/(\d+)')
_DEFAULT_STATE = str(Path.home() / '.ums-crawler' / 'spg_state.json')
_PAGE_SIZE = 30
_DEFAULT_UA = ('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 '
               '(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36')


def _load_cookies(path: str) -> httpx.Cookies:
    """从 Playwright storage_state 读会话 cookie（不落仓库：路径由 UMS_SPG_STATE 指定）"""
    with open(path, encoding='utf-8') as f:
        state = json.load(f)
    jar = httpx.Cookies()
    for c in state.get('cookies', []):
        jar.set(c['name'], c['value'], domain=c.get('domain'), path=c.get('path', '/'))
    return jar


class SpgConnectConnector(Connector):
    """会员 API 连接器：Connect 文档流（列表分页）+ 文档详情（正文/作者/附件）"""

    def __init__(self, selector_config: dict):
        self.cfg = selector_config
        self.limiter = AsyncLimiter(1, self.cfg.get('request_interval_sec', 3))
        self._jar: httpx.Cookies | None = None

    # ---------- 会话 ----------
    def _cookies(self) -> httpx.Cookies:
        if self._jar is None:
            path = os.environ.get('UMS_SPG_STATE') or self.cfg.get('state_path') or _DEFAULT_STATE
            if not os.path.exists(path):
                alert_credential(
                    'S&P Global Connect', '会话文件缺失',
                    detail=f'未找到会话文件 {path}',
                    hint='请在本机手动登录后以 storage_state 覆盖该文件，或用 UMS_SPG_STATE 指定路径')
                raise RuntimeError(
                    f'未找到 S&P Global 会话文件 {path}（本机手动登录后以其 storage_state 覆盖，'
                    f'或用环境变量 UMS_SPG_STATE 指定路径）')
            self._jar = _load_cookies(path)
        return self._jar

    def _alert_if_auth_error(self, resp: httpx.Response) -> None:
        """接口 401/403 视为会员登录态失效，触发登录态告警（去重由告警通道负责）"""
        if resp.status_code in (401, 403):
            alert_credential(
                'S&P Global Connect', '登录态失效/无权限',
                detail=f'{resp.status_code} {resp.reason_phrase} {resp.request.url}',
                hint='会话已失效，请重新登录生成新的 storage_state 覆盖 UMS_SPG_STATE 指向文件')

    def _headers(self, with_json: bool = False) -> dict:
        headers = {
            'User-Agent': (self.cfg.get('headers') or {}).get('User-Agent', _DEFAULT_UA),
            'Accept': 'application/json, text/plain, */*',
            'Referer': 'https://connect.spglobal.com/',
            'X-Requested-With': 'XMLHttpRequest',
            'Origin': 'https://connect.spglobal.com',
        }
        if with_json:
            headers['Content-Type'] = 'application/json'
        return headers

    @retry(stop=stop_after_attempt(3), wait=wait_exponential(multiplier=1, min=2, max=10))
    async def _post_json(self, client: httpx.AsyncClient, path: str, body: dict) -> dict:
        async with self.limiter:
            resp = await client.post(PROXY_BASE + path, json=body,
                                     headers=self._headers(with_json=True),
                                     timeout=self.cfg.get('request_timeout_sec', 30))
            self._alert_if_auth_error(resp)
            resp.raise_for_status()
            return resp.json()

    @retry(stop=stop_after_attempt(3), wait=wait_exponential(multiplier=1, min=2, max=10))
    async def _get_json(self, client: httpx.AsyncClient, path: str, params: dict) -> dict:
        async with self.limiter:
            resp = await client.get(PROXY_BASE + path, params=params, headers=self._headers(),
                                    timeout=self.cfg.get('request_timeout_sec', 30))
            self._alert_if_auth_error(resp)
            resp.raise_for_status()
            return resp.json()

    # ---------- 列表 ----------
    @staticmethod
    def _parse_search_response(data: dict) -> list[ItemRef]:
        """纯解析：/search/v2/documents 响应 → ItemRef（供回归测试，不发请求）"""
        refs: list[ItemRef] = []
        for d in data.get('documents') or []:
            key = d.get('documentKey') or {}
            source, source_id = key.get('source'), key.get('sourceId')
            if not source or source_id is None:
                continue
            refs.append(ItemRef(
                source_code='P-09',
                detail_url=f'{DOC_BASE}/document/show/{source}/{source_id}',
                list_title=d.get('title'),
                list_publish_time=parse_publish_time(d.get('publishedDate')),
            ))
        return refs

    async def fetch_list(self, config: dict, since: datetime | None = None,
                         until: datetime | None = None) -> list[ItemRef]:
        refs: list[ItemRef] = []
        seen: set[str] = set()
        streams = self.cfg.get('streams') or []
        page_size = int(self.cfg.get('page_size', _PAGE_SIZE))
        max_pages = int(self.cfg.get('max_pages', 3))
        per_stream_cap = int(self.cfg.get('max_items_per_stream', 60))
        total_cap = int(self.cfg.get('max_items', 200))
        async with httpx.AsyncClient(cookies=self._cookies(),
                                     verify=self.cfg.get('verify_ssl', True)) as client:
            for stream in streams:
                session_id = str(uuid.uuid4())
                stream_count = 0
                for page in range(max_pages):
                    body = {
                        'stream': stream,
                        'searchFor': '',
                        'order': 'ByDate',
                        'filters': '[]',
                        'offset': str(page * page_size),
                        'isNewSearch': True,
                        'searchSessionId': session_id,
                        'srgProfile': 'content',
                        'showRelevancyScore': False,
                        'allowFeaturedDocuments': False,
                        'keywordMode': '',
                    }
                    data = await self._post_json(client, SEARCH_DOCS, body)
                    docs = data.get('documents') or []
                    if not docs:
                        break
                    page_times: list[datetime] = []
                    for ref in self._parse_search_response(data):
                        if ref.detail_url in seen:
                            continue
                        seen.add(ref.detail_url)
                        refs.append(ref)
                        stream_count += 1
                        if ref.list_publish_time:
                            page_times.append(ref.list_publish_time)
                    # 区间抓取：列表按日期倒序，本页最旧已早于 since 时后续页只会更旧，停止本 stream 翻页
                    if since is not None and page_times and min(page_times) < since:
                        break
                    if stream_count >= per_stream_cap or len(refs) >= total_cap:
                        break
                if len(refs) >= total_cap:
                    break
        return refs[:total_cap]

    # ---------- 详情 ----------
    def _build_draft(self, doc: dict, ref: ItemRef) -> RawItemDraft:
        """纯解析：/masterviewer-api/v1/Document 的 document 对象 → RawItemDraft（供回归测试）"""
        meta = doc.get('metaData') or {}
        title = (meta.get('title') or ref.list_title or '').strip()
        body = self._html_to_text(doc.get('html') or '')
        author = _clean_text(', '.join(a.get('name', '') for a in doc.get('authors') or []
                                       if a.get('name')))
        publish_time = ref.list_publish_time or parse_publish_time(meta.get('publishDate'))
        return RawItemDraft(
            source_code=ref.source_code,
            title=title,
            body=body,
            author=author,
            publish_time=publish_time,
            original_url=ref.detail_url,
            language=self.cfg.get('language', 'en'),
        )

    @staticmethod
    def _html_to_text(html: str) -> str | None:
        """文档 HTML → 纯文本：剔除脚本/样式，每个文本节点一行（压缩空白保留段落）"""
        sel = Selector(text=html)
        for bad in sel.root.xpath('//script | //style | //noscript'):
            parent = bad.getparent()
            if parent is not None:
                parent.remove(bad)
        parts = [t.strip() for t in sel.xpath('//text()').getall() if t and t.strip()]
        return _clean_text('\n'.join(parts))

    async def _collect_attachments(self, client: httpx.AsyncClient, doc: dict) -> list[dict]:
        """详情内 PDF 附件 → [{name,url,ext,text}]（经 302 跳 file CDN 下载，pypdf 抽正文）"""
        attachments: list[dict] = []
        limit = int(self.cfg.get('max_attachments', 1))
        for a in (doc.get('attachments') or [])[:limit * 2]:
            rel = (a.get('url') or '').strip()
            if not rel:
                continue
            ext = (a.get('fileExtension') or '').lower()
            if ext != 'pdf':
                continue
            url = rel if rel.startswith('http') else DOC_BASE + rel
            name = (a.get('title') or rel.rsplit('/', 1)[-1]).strip()
            try:
                async with self.limiter:
                    resp = await client.get(url, headers={'User-Agent': self._headers()['User-Agent'],
                                                          'Accept': '*/*'},
                                            timeout=self.cfg.get('request_timeout_sec', 30),
                                            follow_redirects=True)
                    resp.raise_for_status()
                    data = resp.content
                if data[:5] != b'%PDF-':
                    continue
                text = _clean_text(WebPageConnector._pdf_extract_text(data))
            except Exception as exc:
                log.warning('[P-09] 附件下载/解析失败 %s: %s', url, exc)
                continue
            if text:
                attachments.append({'name': name, 'url': url, 'ext': ext, 'text': text})
            if len(attachments) >= limit:
                break
        return attachments

    async def fetch_detail(self, ref: ItemRef) -> RawItemDraft:
        m = _DOC_URL_RE.search(ref.detail_url)
        if not m:
            raise ValueError(f'无法从详情 URL 解析 documentKey: {ref.detail_url}')
        source, source_id = m.group(1), m.group(2)
        async with httpx.AsyncClient(cookies=self._cookies(),
                                     verify=self.cfg.get('verify_ssl', True)) as client:
            data = await self._get_json(client, DOC_DETAIL, {'source': source, 'sourceId': source_id})
            doc = (data or {}).get('document') or {}
            draft = self._build_draft(doc, ref)
            if self.cfg.get('follow_attachments'):
                attachments = await self._collect_attachments(client, doc)
                draft.attachments = attachments
                att_text = WebPageConnector._attachments_text_from(attachments)
                if att_text:
                    draft.body = '\n\n'.join(x for x in [draft.body, att_text] if x)
            return draft
