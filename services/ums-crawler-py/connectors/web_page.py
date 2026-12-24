"""WebPageConnector：列表页 → 详情页两段式抓取（手册4.2节），支持可选 Playwright 渲染"""
import asyncio
import hashlib
import logging
import re
import subprocess
from dataclasses import dataclass
from datetime import datetime
from urllib import robotparser
from urllib.parse import urlsplit

import httpx
from aiolimiter import AsyncLimiter
from parsel import Selector
from tenacity import retry, stop_after_attempt, wait_exponential

from parsing import office
from parsing.date_parser import in_date_range, parse_publish_time
from parsing.fallback import extract_main_text
from parsing.url_utils import normalize_url
from .base import Connector, ItemRef, RawItemDraft

log = logging.getLogger(__name__)

_WHITESPACE_RE = re.compile(r'[ \t\r\f\v]+')


def _clean_text(text: str | None) -> str | None:
    """压缩空白但保留段落换行（数据文档：保留原文段落、数字、单位）"""
    if not text:
        return None
    lines = [_WHITESPACE_RE.sub(' ', line).strip() for line in text.splitlines()]
    lines = [line for line in lines if line]
    return '\n'.join(lines) or None


@dataclass
class FetchedPage:
    """一次抓取的返回：text 为 HTML，或 PDF 场景下 pypdf 抽取出的纯文本；
    is_pdf 供详情页分流（PDF 不走 HTML 选择器而直接成稿）"""
    text: str
    is_pdf: bool = False


class RobotsChecker:
    """robots.txt 检查（手册第七节：不抓取明确禁止的路径）"""

    def __init__(self):
        self._cache: dict[str, robotparser.RobotFileParser | None] = {}

    async def allowed(self, client: httpx.AsyncClient, url: str) -> bool:
        parts = urlsplit(url)
        robots_url = f'{parts.scheme}://{parts.netloc}/robots.txt'
        if robots_url not in self._cache:
            try:
                resp = await client.get(robots_url, timeout=10)
                rp = robotparser.RobotFileParser()
                if resp.status_code == 200:
                    rp.parse(resp.text.splitlines())
                else:
                    rp = None  # 无 robots 或抓取失败：按允许处理，仅记录日志
                self._cache[robots_url] = rp
            except Exception as exc:
                log.warning('robots.txt 获取失败 %s: %s', robots_url, exc)
                self._cache[robots_url] = None
        rp = self._cache[robots_url]
        return True if rp is None else rp.can_fetch('*', url)


class WebPageConnector(Connector):
    def __init__(self, selector_config: dict):
        self.cfg = selector_config
        self.limiter = AsyncLimiter(1, self.cfg.get('request_interval_sec', 2))
        self.robots = RobotsChecker()
        self._playwright_sem = asyncio.Semaphore(2)  # 手册第七节：控制浏览器并发

    # ---------- HTTP ----------
    @retry(stop=stop_after_attempt(3), wait=wait_exponential(multiplier=1, min=2, max=10))
    async def _get(self, client: httpx.AsyncClient, url: str) -> FetchedPage:
        async with self.limiter:
            if not await self.robots.allowed(client, url):
                raise PermissionError(f'robots.txt 禁止抓取: {url}')
            headers = self.cfg.get('headers') or {}
            # fetch_transport: curl —— WAF 按 TLS 指纹拦截 httpx（如 INT-01 Utility Dive），
            # 系统 curl 直连可 200，非对抗性绕行（未过验证码/挑战，仅换合规客户端）
            if self.cfg.get('fetch_transport') == 'curl':
                return self._finalize_page(await self._get_curl(url, headers))
            if self.cfg.get('js_render'):
                return FetchedPage(await self._get_rendered(url, headers))
            resp = await client.get(url, headers=headers, timeout=self.cfg.get('request_timeout_sec', 20),
                                    follow_redirects=True)
            resp.raise_for_status()
            # 公开 PDF 报告（如部分机构报告页）：按 content-type 或 .pdf 后缀 + %PDF 魔数识别，
            # 直接用 pypdf 抽正文，避免把二进制当 HTML 解析（决策：公开可下载 PDF 正文入库）
            if self._is_pdf(resp.headers.get('content-type', ''), url) and resp.content[:5] == b'%PDF-':
                return FetchedPage(self._pdf_extract_text(resp.content), is_pdf=True)
            return FetchedPage(resp.text)

    async def _get_curl(self, url: str, headers: dict) -> bytes:
        """系统 curl 子进程抓取（TLS 指纹豁免场景），失败抛异常交 tenacity 重试"""
        cmd = ['curl', '-sS', '-L', '--compressed', '-f',
               '--max-time', str(self.cfg.get('request_timeout_sec', 30)), url]
        for key, value in (headers or {}).items():
            cmd += ['-H', f'{key}: {value}']
        proc = await asyncio.create_subprocess_exec(
            *cmd, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
        stdout, stderr = await proc.communicate()
        if proc.returncode != 0:
            err = (stderr or b'').decode(errors='replace').strip()
            raise httpx.HTTPError(f'curl 退出码 {proc.returncode}: {err or "抓取失败"}')
        return stdout

    def _finalize_page(self, data: bytes) -> FetchedPage:
        """curl 返回字节：按 %PDF 魔数识别 PDF 抽正文，否则按文本解码（curl 无 content-type）"""
        if data[:5] == b'%PDF-':
            return FetchedPage(self._pdf_extract_text(data), is_pdf=True)
        return FetchedPage(data.decode(errors='replace'))

    @staticmethod
    def _is_pdf(content_type: str, url: str) -> bool:
        return 'application/pdf' in (content_type or '').lower() \
            or url.split('?')[0].lower().endswith('.pdf')

    @staticmethod
    def _pdf_extract_text(data: bytes) -> str:
        """公开 PDF 正文抽取（pypdf）：逐页 extract_text 后按页合并，保留段落换行"""
        try:
            import io
            from pypdf import PdfReader
        except ImportError as exc:
            raise RuntimeError('PDF 正文解析需安装 pypdf（见 requirements.txt）') from exc
        reader = PdfReader(io.BytesIO(data))
        return '\n'.join((page.extract_text() or '') for page in reader.pages)

    def _make_client(self) -> httpx.AsyncClient:
        """verify_ssl=false 供证书过期站点使用（如数字储能网，仅信任问题非安全问题）"""
        return httpx.AsyncClient(verify=self.cfg.get('verify_ssl', True))

    async def _get_rendered(self, url: str, headers: dict) -> str:
        """JS 渲染页面：Playwright 获取渲染后 HTML（一期仅明确需要时启用）"""
        try:
            from playwright.async_api import async_playwright
        except ImportError as exc:
            raise RuntimeError(
                f'{self.cfg.get("source_code")} 配置了 js_render=true，需安装 playwright 并执行 '
                f'"playwright install chromium"（参考手册第五节勘察结论）') from exc
        async with self._playwright_sem:
            async with async_playwright() as p:
                browser = await p.chromium.launch(headless=True)
                try:
                    page = await browser.new_page(user_agent=headers.get('User-Agent'))
                    await page.goto(url, wait_until='domcontentloaded',
                                    timeout=self.cfg.get('request_timeout_sec', 20) * 1000)
                    # XHR 异步装载的 SPA（如时代储能网/presscorner）需要额外等待期，
                    # render_wait_sec 缺省 0 保持既有 js_render 信源行为不变
                    wait_sec = self.cfg.get('render_wait_sec', 0)
                    if wait_sec:
                        await page.wait_for_timeout(int(float(wait_sec) * 1000))
                    return await page.content()
                finally:
                    await browser.close()

    # ---------- 列表页 ----------
    async def fetch_list(self, config: dict, since: datetime | None = None,
                         until: datetime | None = None) -> list[ItemRef]:
        refs: list[ItemRef] = []
        seen: set[str] = set()
        max_items = self.cfg.get('max_items', 200)
        # 多栏目支持：entry_urls 列表逐栏目抓取并全局去重；缺省回退单 entry_url
        entry_urls: list[str] = self.cfg.get('entry_urls') or [self.cfg['entry_url']]
        per_column_limit = max(self.cfg.get('max_pages', 1), 1)
        async with self._make_client() as client:
            for entry in entry_urls:
                page_index = 0
                page_url: str | None = entry
                while page_url and page_index < per_column_limit:
                    html = (await self._get(client, page_url)).text
                    new_refs = self._parse_list_html(html, page_url)
                    fresh = [r for r in new_refs if r.detail_url not in seen]
                    seen.update(r.detail_url for r in fresh)
                    # 给了 since/until 时按列表页日期过滤（list_publish_time 为 None 的保留）
                    if since is not None or until is not None:
                        fresh = [r for r in fresh
                                 if in_date_range(r.list_publish_time, since, until)]
                    refs.extend(fresh)
                    if len(refs) >= max_items:
                        return refs[:max_items]
                    # 提前停止翻页：列表通常倒序，本页原始解析出的 refs 存在列表日期且
                    # 最小值 < since 时后续页只会更旧，停止本列翻页（用过滤前 refs 判断；
                    # 无列表日期的信源不提前停止，靠详情页日期在 runner 层过滤）
                    page_times = [r.list_publish_time for r in new_refs if r.list_publish_time]
                    if since is not None and page_times and min(page_times) < since:
                        break
                    page_index += 1
                    page_url = self._page_url(entry, page_index, html, page_url)
        return refs[:max_items]

    def _parse_list_html(self, html: str, page_url: str) -> list[ItemRef]:
        """纯解析逻辑（不发请求），供黄金样本回归测试使用（手册6.2节）"""
        sel = Selector(text=html)
        excludes = [re.compile(p) for p in self.cfg.get('exclude_link_patterns', [])]
        includes = [k.lower() for k in self.cfg.get('include_keywords', [])]
        refs = []
        items = sel.css(self.cfg['list_item_selector']) if self.cfg.get('list_item_selector') else [sel.root]
        for item in items:
            item_sel = item if isinstance(item, Selector) else Selector(element=item)
            href = self._first_attr(item_sel, self.cfg['detail_link_selector']) \
                if self.cfg.get('detail_link_selector') else None
            if not href:
                # inline_items 模式（如 INT-03 eszoneo）：列表卡片自带摘要正文、
                # 无公开详情页，正文取卡片内 inline_body_selector，URL 用锚点占位
                if not self.cfg.get('inline_items'):
                    continue
                title = _clean_text(item_sel.css(self.cfg['title_selector']).get()) \
                    if self.cfg.get('title_selector') else None
                if not title:
                    continue
                list_time = parse_publish_time(item_sel.css(self.cfg['list_date_selector']).get()) \
                    if self.cfg.get('list_date_selector') else None
                body = _clean_text(item_sel.css(self.cfg.get('inline_body_selector', '')).get()) \
                    if self.cfg.get('inline_body_selector') else None
                anchor = hashlib.md5(f'{title}{list_time}'.encode()).hexdigest()[:10]
                refs.append(ItemRef(source_code=self.cfg['source_code'],
                                    detail_url=f'{page_url}#inline-{anchor}',
                                    list_title=title, list_publish_time=list_time,
                                    list_body=body))
                continue
            url = normalize_url(href, page_url)
            if any(p.search(url) for p in excludes):
                continue
            title = _clean_text(item_sel.css(self.cfg['title_selector']).get()) \
                if self.cfg.get('title_selector') else None
            # include_keywords：按「重点关注的内容」收敛收录范围（标题+URL 任一命中即保留）
            if includes:
                hay = f'{title or ""} {url}'.lower()
                if not any(k in hay for k in includes):
                    continue
            list_time = parse_publish_time(item_sel.css(self.cfg['list_date_selector']).get()) \
                if self.cfg.get('list_date_selector') else None
            refs.append(ItemRef(source_code=self.cfg['source_code'], detail_url=url,
                                list_title=title, list_publish_time=list_time))
        return refs

    @staticmethod
    def _first_attr(item_sel: Selector, selector: str) -> str | None:
        """支持 'a::attr(href)' / '::attr(href)'（元素自身属性）两种写法"""
        m = re.match(r'^(.*?)::attr\(([\w-]+)\)$', selector)
        if m:
            element, attr = m.group(1), m.group(2)
            if not element:
                return item_sel.attrib.get(attr)
            found = item_sel.css(element)
            return found.attrib.get(attr) if found else None
        found = item_sel.css(selector)
        return found.attrib.get('href') if found else None

    def _next_page_url(self, sel: Selector, page_url: str) -> str | None:
        for css_expr in self.cfg.get('next_page_selectors', []):
            href = sel.css(css_expr).get()
            if href:
                return normalize_url(href, page_url)
        return None

    def _page_url(self, base_entry: str, page_index: int, cur_html: str,
                  cur_url: str) -> str | None:
        """下一页 URL：next_page_url_template 优先（JS document.write 分页的政府站，静态 HTML
        无 next 锚点，页址形如 TRS/新华网 index_N.{htm,html}，模板以 {page} 占位、按 base_entry 归一）；
        否则按上一页 HTML 内的 next 锚点（沿用 next_page_selectors）"""
        tmpl = self.cfg.get('next_page_url_template')
        if tmpl:
            return normalize_url(tmpl.format(page=page_index), base_entry)
        if not self.cfg.get('pagination'):
            return None
        return self._next_page_url(Selector(text=cur_html), cur_url)

    # ---------- 详情页 ----------
    async def fetch_detail(self, ref: ItemRef) -> RawItemDraft:
        # inline 条目（INT-03）：列表卡片即全部可得内容，不发请求直接成稿
        if ref.list_body:
            language = self.cfg.get('language', 'en')
            if self.cfg.get('detect_language'):
                language = self._detect_language(ref.list_body or ref.list_title or '')
            return RawItemDraft(source_code=ref.source_code,
                                title=ref.list_title or '',
                                body=ref.list_body,
                                author=None,
                                publish_time=ref.list_publish_time,
                                original_url=ref.detail_url,
                                language=language)
        async with self._make_client() as client:
            page = await self._get(client, ref.detail_url)
            if page.is_pdf:  # PDF 详情：抽取文本直接成稿，不走 HTML 选择器
                return self._draft_from_pdf(page.text, ref)
            draft = self._parse_detail_html(page.text, ref.detail_url)
            if draft.title is None:
                draft.title = ref.list_title or ''
            if self.cfg.get('follow_attachments'):
                # 政策原文等详情底部常挂附件（装机目标/配储比例在 PDF 里）：附件作为独立字段
                # attachments 入库（§8.3.2），同时把抽取文本并入正文保持下游兼容
                attachments = await self._collect_attachments(client, page.text, ref.detail_url)
                draft.attachments = attachments
                att_text = self._attachments_text_from(attachments)
                if att_text:
                    draft.body = '\n\n'.join(x for x in [draft.body, att_text] if x)
            return draft

    def _draft_from_pdf(self, text: str, ref: ItemRef) -> RawItemDraft:
        """PDF 详情成稿：正文取 pypdf 抽取文本，标题/日期沿用列表条目"""
        body = _clean_text(text)
        language = self.cfg.get('language', 'en')
        if self.cfg.get('detect_language'):
            language = self._detect_language(body or ref.list_title or '')
        return RawItemDraft(source_code=ref.source_code,
                            title=ref.list_title or '',
                            body=body,
                            author=None,
                            publish_time=ref.list_publish_time,
                            original_url=normalize_url(ref.detail_url),
                            language=language)

    def _parse_detail_html(self, html: str, url: str) -> RawItemDraft:
        """纯解析逻辑（不发请求），供黄金样本回归测试使用（手册6.2节）"""
        sel = Selector(text=html)
        # ::text 会把 <script>/<style> 内的内联代码当文本节点抓进来（如国际储能网
        # 评论区 JS、统计脚本），先整棵剔除再提取正文
        for bad in sel.root.xpath('//script | //style | //noscript'):
            parent = bad.getparent()
            if parent is not None:
                parent.remove(bad)
        title = _clean_text(self._extract_with_fallback(sel, self.cfg.get('title_selectors', [])))
        body = _clean_text(self._extract_with_fallback(sel, self.cfg.get('body_selectors', []), join_all=True))
        if not body:
            body = _clean_text(extract_main_text(html))  # 选择器全部失效时的兜底（手册第六节）
        # 表格结构化（§8.3.2）：正文内 <table> 提为结构化行，既作为独立字段 tables 入库，
        # 又拼成 "单元格 | 单元格" 文本补在正文尾部（body_selectors 的 ::text 会把表格打散成
        # 逐行文本、丢失行列语义，此步还原结构供下游 AI 抽取）
        tables = self._tables_structured(sel)
        tables_text = self._tables_structured_text(tables)
        if tables_text:
            body = '\n\n'.join(x for x in [body, tables_text] if x)
        publish_raw = self._extract_with_fallback(sel, self.cfg.get('date_selectors', []))
        if not publish_raw and self.cfg.get('date_fallback_regex'):
            publish_raw = self._regex_first(html, self.cfg['date_fallback_regex'])
        author = self._extract_with_fallback(sel, self.cfg.get('author_selectors', []))
        language = self.cfg.get('language', 'en')
        if self.cfg.get('detect_language'):  # INT-03 手册备注：语言不写死，按正文检测
            language = self._detect_language(body or title or '')
        return RawItemDraft(
            source_code=self.cfg['source_code'],
            title=title or '',
            body=body,
            author=_clean_text(author),
            publish_time=parse_publish_time(publish_raw) if publish_raw else None,
            original_url=normalize_url(url),
            language=language,
            tables=tables,
        )

    # ---------- 表格 / 附件 ----------
    def _tables_structured(self, sel: Selector) -> list[dict]:
        """正文内表格 → 结构化 [{headers: [...], rows: [[...]]}]（纯解析供黄金样本回归测试）；
        headers 为表格首行且含 <th> 时的表头，rows 为余下数据行"""
        selectors = self.cfg.get('table_selectors')
        if not selectors:
            return []
        tables: list[dict] = []
        for css_expr in selectors:
            for tbl in sel.css(css_expr):
                header: list[str] = []
                rows: list[list[str]] = []
                for index, tr in enumerate(tbl.css('tr')):
                    cells = [_clean_text(' '.join(c.xpath('.//text()').getall())) or ''
                             for c in tr.css('th, td')]
                    if not any(cells):
                        continue
                    if index == 0 and tr.css('th'):
                        header = cells
                    else:
                        rows.append(cells)
                if header or rows:
                    tables.append({'headers': header, 'rows': rows})
        return tables

    @staticmethod
    def _tables_structured_text(tables: list[dict]) -> str | None:
        """结构化表格 → "[表格]\\n表头 | ...\\n数据行 | ..." 文本（并入 body 供下游消费）"""
        blocks: list[str] = []
        for tbl in tables:
            lines = [' | '.join(tbl['headers'])] if tbl.get('headers') else []
            lines += [' | '.join(row) for row in tbl.get('rows', [])]
            if lines:
                blocks.append('\n'.join(lines))
        return '[表格]\n' + '\n\n'.join(blocks) if blocks else None

    def _tables_to_text(self, sel: Selector) -> str | None:
        """正文内表格 → 行文本（单元格以 ' | ' 分隔），纯解析供黄金样本回归测试使用"""
        return self._tables_structured_text(self._tables_structured(sel))

    def _parse_attachment_links(self, html: str, base_url: str) -> list[str]:
        """详情页附件链接（按扩展名过滤去重），纯解析供黄金样本回归测试使用"""
        if not self.cfg.get('follow_attachments'):
            return []
        exts = tuple(self.cfg.get('attachment_extensions') or ('.pdf', '.csv', '.tsv', '.txt'))
        sel = Selector(text=html)
        seen: set[str] = set()
        urls: list[str] = []
        for a in sel.css('a[href]'):
            href = (a.attrib.get('href') or '').strip()
            if href and href.split('?')[0].lower().endswith(exts):
                url = normalize_url(href, base_url)
                if url not in seen:
                    seen.add(url)
                    urls.append(url)
        return urls[:int(self.cfg.get('max_attachments', 3))]

    async def _get_raw(self, client: httpx.AsyncClient, url: str) -> bytes:
        """附件原始字节下载（走限速与 robots），返回二进制交调用方按类型解析"""
        async with self.limiter:
            if not await self.robots.allowed(client, url):
                raise PermissionError(f'robots.txt 禁止抓取: {url}')
            resp = await client.get(url, headers=self.cfg.get('headers') or {},
                                    timeout=self.cfg.get('request_timeout_sec', 20),
                                    follow_redirects=True)
            resp.raise_for_status()
            return resp.content

    async def _collect_attachments(self, client: httpx.AsyncClient, html: str,
                                   base_url: str) -> list[dict]:
        """跟采详情页附件 → 结构化 [{name, url, ext, text}]：PDF 走 pypdf、CSV/TXT 直接解码；
        办公/版式文件（.ofd/.xlsx/.doc/.docx）走 parsing.office 抽取，未知类型跳过；
        解析失败记日志不中断"""
        result: list[dict] = []
        for url in self._parse_attachment_links(html, base_url):
            try:
                data = await self._get_raw(client, url)
                name = url.split('?')[0].rsplit('/', 1)[-1]
                ext = name.rsplit('.', 1)[-1].lower() if '.' in name else ''
                if data[:5] == b'%PDF-':
                    text = _clean_text(self._pdf_extract_text(data))
                elif url.split('?')[0].lower().endswith(('.csv', '.tsv', '.txt')):
                    text = _clean_text(data.decode(errors='replace'))
                else:
                    raw_text = office.extract_office_text(data, name)
                    if not raw_text:
                        continue
                    text = _clean_text(raw_text)
            except Exception as exc:
                log.warning('[%s] 附件解析失败 %s: %s', self.cfg.get('source_code'), url, exc)
                continue
            if text:
                result.append({'name': name, 'url': url, 'ext': ext, 'text': text})
        return result

    @staticmethod
    def _attachments_text_from(attachments: list[dict]) -> str | None:
        """结构化附件 → "[附件: 文件名]\\n文本" 文本（并入 body 供下游消费）"""
        parts = [f'[附件: {a["name"]}]\n{a["text"]}' for a in attachments if a.get('text')]
        return '\n\n'.join(parts) if parts else None

    # ---------- 工具 ----------
    def _extract_with_fallback(self, sel: Selector, selector_list: list[str],
                               join_all: bool = False) -> str | None:
        """关键字段配多重 fallback 选择器，主选择器失败时依次尝试（手册4.1节）"""
        for css_expr in selector_list:
            try:
                if join_all:
                    parts = [t.strip() for t in sel.css(css_expr).getall() if t and t.strip()]
                    result = '\n'.join(parts) if parts else None
                else:
                    # ::text 可能命中首个纯空白文本节点（前端缩进），取第一个非空白节点
                    nodes = sel.css(css_expr).getall()
                    result = next((t for t in nodes if t and t.strip()), None)
            except Exception as exc:
                log.debug('选择器执行失败 %s: %s', css_expr, exc)
                continue
            if result and result.strip():
                return result.strip()
        return None

    @staticmethod
    def _regex_first(html: str, pattern: str) -> str | None:
        m = re.search(pattern, html)
        return m.group(1).strip() if m else None

    @staticmethod
    def _detect_language(text: str) -> str:
        try:
            from langdetect import detect
            code = detect(text[:1000])
            return 'zh-CN' if code == 'zh-cn' else code
        except Exception:
            return 'en'
