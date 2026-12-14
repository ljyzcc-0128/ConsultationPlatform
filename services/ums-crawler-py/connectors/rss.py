"""RssConnector：RSS 2.0 / Atom 订阅源连接器（fetch_method: RSS/XML）

列表直接来自订阅源 XML 的 item/entry（标题 / 链接 / 日期）；正文口径遵循
《资讯来源汇总》要求「原文链接及正文」，与 ApiConnector 保持一致：
- 默认抓每条 <link> 对应的详情页正文（复用 WebPageConnector，HTML/PDF 分流不变）；
- 订阅源 description/content 即全文的源（如 INT-14 Nord Pool 新闻稿 feed「全文 description
  齐全」）可置 body_from_feed=true，直接用 feed 正文成稿、不再请求详情页
  （该站详情页为 Alpine.js/XHR 注入，静态不可抓，见 int_14 yaml 勘察结论）。

命名空间无关解析：RSS/Atom 的命名空间各异（Atom 默认命名空间、content:encoded 等），
统一按元素标签 local-name（去命名空间、转小写）匹配，避免为每个源写死 xpath 命名空间前缀。
"""
import html
import logging
import re
import xml.etree.ElementTree as ET
from datetime import datetime

import httpx
from aiolimiter import AsyncLimiter
from tenacity import retry, stop_after_attempt, wait_exponential

from parsing.date_parser import in_date_range, parse_publish_time
from parsing.url_utils import normalize_url
from .base import Connector, ItemRef, RawItemDraft
from .web_page import WebPageConnector, _clean_text

log = logging.getLogger(__name__)

# feed 正文里常见块级标签 → 换行（保留段落），再剔除其余标签、解码实体
_BLOCK_TAG_RE = re.compile(r'<(?:br|/p|/div|/li|/h[1-6]|/tr)\s*/?>', re.IGNORECASE)
_TAG_RE = re.compile(r'<[^>]+>')
# 正文来源优先级：全文（content:encoded / Atom content）> 摘要（description / summary）
_BODY_TAG_ORDER = ('encoded', 'content', 'description', 'summary')
_DATE_TAGS = {'pubdate', 'published', 'updated', 'date', 'issued', 'created'}
_ITEM_TAGS = {'item', 'entry'}


def _local(tag) -> str:
    """元素标签去命名空间并转小写（'{ns}pubDate' → 'pubdate'；注释节点等非 str 返回空串）"""
    return tag.rsplit('}', 1)[-1].lower() if isinstance(tag, str) else ''


def _text_of(elem) -> str | None:
    text = ''.join(elem.itertext()).strip()
    return text or None


def _html_to_text(raw: str | None) -> str | None:
    """feed 内嵌 HTML 正文 → 纯文本（块级标签转换行、剔除标签、解码实体、压缩空白）"""
    if not raw:
        return None
    text = _BLOCK_TAG_RE.sub('\n', raw)
    text = _TAG_RE.sub('', text)
    return _clean_text(html.unescape(text))


class RssConnector(Connector):
    """RSS 2.0 / Atom 订阅源连接器"""

    def __init__(self, selector_config: dict):
        self.cfg = selector_config
        self.limiter = AsyncLimiter(1, self.cfg.get('request_interval_sec', 2))
        # 惰性构造：仅在需要抓详情页正文时复用网页连接器（body_from_feed=true 时不构造）
        self._web: WebPageConnector | None = None

    # ---------- 订阅源列表 ----------
    def _feed_urls(self) -> list[str]:
        urls = self.cfg.get('feed_urls')
        if urls:
            return list(urls)
        single = self.cfg.get('feed_url')
        if single:
            return [single]
        raise ValueError(f'{self.cfg.get("source_code")} 配置了 RSS 连接器但缺少 feed_url/feed_urls')

    @retry(stop=stop_after_attempt(3), wait=wait_exponential(multiplier=1, min=2, max=10))
    async def _fetch_feed(self, client: httpx.AsyncClient, url: str) -> bytes:
        async with self.limiter:
            resp = await client.get(url, headers=self.cfg.get('headers') or {},
                                    timeout=self.cfg.get('request_timeout_sec', 20),
                                    follow_redirects=True)
            resp.raise_for_status()
            # 返回字节：交 ElementTree 依 <?xml encoding> 声明解码，避免 str 声明的编码冲突
            return resp.content

    @staticmethod
    def _parse_items(feed: str | bytes) -> list[dict]:
        """纯解析（不发请求）：RSS item / Atom entry → [{title, link, date, body}]，供单测驱动"""
        raw = feed if isinstance(feed, (bytes, bytearray)) else str(feed).encode('utf-8')
        # 远程 XML 为不可信输入：含 DTD/ENTITY 声明时拒绝解析（防实体膨胀等解析器攻击）
        lowered = raw.lower()
        if b'<!doctype' in lowered or b'<!entity' in lowered:
            raise ValueError('RSS/XML 订阅源含 DTD/ENTITY 声明，已拒绝解析（安全考量）')
        root = ET.fromstring(raw)
        items: list[dict] = []
        for elem in root.iter():
            if _local(elem.tag) not in _ITEM_TAGS:
                continue
            items.append({
                'title': RssConnector._item_title(elem),
                'link': RssConnector._item_link(elem),
                'date': RssConnector._item_date(elem),
                'body': RssConnector._item_body(elem),
            })
        return items

    @staticmethod
    def _item_title(elem) -> str | None:
        for child in elem:
            if _local(child.tag) == 'title':
                return _text_of(child)
        return None

    @staticmethod
    def _item_link(elem) -> str | None:
        """RSS 2.0 <link>URL</link>；Atom <link rel="alternate" href="URL"/>（优先 alternate，
        退回无 rel 的 href，最后退回 <id> 的 http 值）"""
        fallback: str | None = None
        for child in elem:
            if _local(child.tag) != 'link':
                continue
            href = (child.get('href') or '').strip()
            rel = (child.get('rel') or '').strip().lower()
            if href:
                if rel in ('', 'alternate'):
                    return href
                fallback = fallback or href
                continue
            text = _text_of(child)  # RSS 2.0：链接文本即 URL
            if text:
                return text
        if fallback:
            return fallback
        for child in elem:  # Atom 无 <link> 时用 <id>
            if _local(child.tag) == 'id':
                text = _text_of(child)
                if text and text.startswith('http'):
                    return text
        return None

    @staticmethod
    def _item_date(elem) -> datetime | None:
        for child in elem:
            if _local(child.tag) in _DATE_TAGS:
                raw = _text_of(child)
                if raw:
                    return parse_publish_time(raw)
        return None

    @staticmethod
    def _item_body(elem) -> str | None:
        """按优先级取 feed 自带正文：content:encoded / Atom content（全文）> description/summary"""
        for name in _BODY_TAG_ORDER:
            for child in elem:
                if _local(child.tag) == name:
                    text = _html_to_text(_text_of(child))
                    if text:
                        return text
        return None

    def _to_ref(self, item: dict, feed_url: str) -> ItemRef | None:
        url = normalize_url(item['link'] or '', base=feed_url)
        if not url:
            return None
        body = item['body'] if self.cfg.get('body_from_feed') else None
        return ItemRef(source_code=self.cfg['source_code'],
                       detail_url=url,
                       list_title=_clean_text(item['title']),
                       list_publish_time=item['date'],
                       list_body=body)

    async def fetch_list(self, config: dict, since: datetime | None = None,
                         until: datetime | None = None) -> list[ItemRef]:
        max_items = int(self.cfg.get('max_items', 200))
        refs: list[ItemRef] = []
        async with httpx.AsyncClient(verify=self.cfg.get('verify_ssl', True)) as client:
            for feed_url in self._feed_urls():
                feed = await self._fetch_feed(client, feed_url)
                for item in self._parse_items(feed):
                    ref = self._to_ref(item, feed_url)
                    if ref is None:
                        continue
                    # 按 feed 列表日期过滤（list_publish_time 为 None 的保留，交详情页日期兜底）
                    if (since is not None or until is not None) \
                            and not in_date_range(ref.list_publish_time, since, until):
                        continue
                    refs.append(ref)
                    if len(refs) >= max_items:
                        return refs
        return refs[:max_items]

    # ---------- 详情 ----------
    def _web_parser(self) -> WebPageConnector:
        if self._web is None:
            self._web = WebPageConnector(self.cfg)
        return self._web

    async def fetch_detail(self, ref: ItemRef) -> RawItemDraft:
        # body_from_feed：feed 自带全文，直接成稿不发请求（与原网页连接器 inline 口径一致）
        if ref.list_body:
            return RawItemDraft(source_code=ref.source_code,
                                title=ref.list_title or '',
                                body=ref.list_body,
                                author=None,
                                publish_time=ref.list_publish_time,
                                original_url=ref.detail_url,
                                language=self.cfg.get('language', 'en'))
        # 默认：抓详情页正文（复用 WebPageConnector，与 ApiConnector 同口径）
        draft = await self._web_parser().fetch_detail(ref)
        if not draft.title:
            draft.title = ref.list_title or ''
        if draft.publish_time is None:  # 详情无日期时回填 feed 日期
            draft.publish_time = ref.list_publish_time
        return draft
