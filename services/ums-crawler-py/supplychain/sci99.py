"""卓创资讯氮气行情采集（sci99.com「早间提示」栏目，每日更新）。

接口契约（2026-11 实测探测）：
- 早间提示正文为付费内容（ASP.NET 页 + 登录墙），登录态三路优先级：
  1) SCI99_COOKIE 环境变量注入（浏览器导出，"k1=v1; k2=v2"）；
  2) SCI99_USERNAME/SCI99_PASSWORD → Playwright 自动登录（抓取要求文档 4.3
     选型：付费墙 + 动态渲染；登录态 Storage State 持久化，避免频繁重登）；
  3) 均未配置时任务报错不 crash。
- 流程：GET 氮气产品页（ig.sci99.com/product/nitrogen）→ 匹配标题含「液氮/氮气」+
  「早间」的最新文章链接 → GET 正文 → 解析「华东」区块价格表（区域|市场|MM月DD日|
  日涨跌）→ 华东区块逐市场一条 QuoteEntry（subject=市场名，data_date=表头价格日期，
  即上一交易日收盘价）
- 抓不到列表/正文/价格时抛 Sci99Error（调用方记为采集失败，不 crash）

⚠ 栏目列表页 URL 因账号权限/栏目调整可能变化，可用 SCI99_MORNING_URL 覆盖；
页面结构需在拿到有效登录态后核对一次，解析为启发式正则，raw 原文摘要上送。
"""
import asyncio
import base64
import json
import logging
import re
import time
from datetime import date as date_cls
from pathlib import Path

import httpx
from tenacity import retry, retry_if_exception, stop_after_attempt, wait_exponential

from settings import SCI99_LOGIN_URL, SCI99_PASSWORD, SCI99_STORAGE_FILE, SCI99_USERNAME

from supplychain.message import QuoteEntry

log = logging.getLogger(__name__)

METRIC = 'sci99-n2-eastchina'
METRIC_NAME = '氮气华东区域价格（卓创早间提示）'
UNIT = '元/吨'
REGION = '华东'

# 标题匹配：氮气/液氮 + 早间（顺序不限，允许少量间隔；2026-11 实测标题为「液氮市场早间提示」）
TITLE_RE = re.compile(r'(?:氮气|液氮)[^早]{0,12}早间|早间[^氮]{0,12}(?:氮气|液氮)')
# 链接提取：<a href="...">标题</a>（相对/绝对路径均可；锚文本允许嵌套标签，随后剥壳）
LINK_RE = re.compile(r'<a[^>]+href=["\']([^"\']+)["\'][^>]*>([\s\S]{4,120}?)</a>')
# 华东区块价格行（『山东 470—540 0—20』格式）：市场名 + 区间价（≥3 位，天然排除
# 涨跌列『0—0』『20—0』小数字对）+ 可选涨跌区间；分隔符兼容全角破折号与半角连字符
_MARKET_ROW_RE = re.compile(
    r'([\u4e00-\u9fa5]{2,6}?)\s*(\d{3,6}(?:\.\d+)?)\s*[—–~\-]\s*(\d{3,6}(?:\.\d+)?)'
    r'(?:\s*(-?\d{1,4})\s*[—–~\-]\s*(-?\d{1,4}))?')
# 表格价格日期表头（『08月05日』——早间提示发布上一交易日收盘价）
_HEADER_DATE_RE = re.compile(r'(\d{1,2})月(\d{1,2})日')
# 华东区块结束的大区标题（表格中紧随其后的区块头）
_REGION_SIBLINGS = ('华中', '华南', '华北', '西北', '东北', '西南')
# 正文可见文本（去 script/style/标签）
SCRIPT_RE = re.compile(r'<(script|style)[^>]*>.*?</\1>', re.IGNORECASE | re.DOTALL)
TAG_RE = re.compile(r'<[^>]+>')
# 正文小标题锚点（早间提示固定结构；用 `\s*` 连接容忍标签→空格造成的断字）
_FACTOR_HEADING_RE = re.compile(r'\s*'.join(re.escape(c) for c in '影响当期市场价格变化的关键因素'))
_TREND_HEADING_RE = re.compile(r'\s*'.join(re.escape(c) for c in '趋势预判'))
# 正文尾部免责/声明类锚点（截断「趋势预判」段落）
_TAIL_MARKERS = ('免责声明', '风险提示', '法律声明', '特别声明', '版权声明', '声明：',
                 '撰写：', '本网站')
# 文章顶部 AI 摘要段落的结束标记（人工智能生成摘要后紧跟此提示）
_SUMMARY_TAIL_MARKER = '内容由AI生成'
# 文章标题中的发布日期「（20261208）」/「（2026-12-08）」
_ARTICLE_DATE_RE = re.compile(r'(\d{4})[年\-/]?(\d{1,2})[月\-/]?(\d{1,2})')


class Sci99Error(Exception):
    """卓创抓取失败（登录墙/结构变化/未解析出价格）——调用方记为采集失败，不 crash"""


# 完整浏览器 UA：截断的 UA（缺 KHTML/Chrome/Safari 段）是 WAF 的常见爬虫判定特征，
# 且需与 Playwright 登录上下文保持一致（同一会话指纹）
_BROWSER_UA = ('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 '
               '(KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36')


def _session_headers(cookie: str) -> dict:
    headers = {
        'User-Agent': _BROWSER_UA,
        'Referer': 'https://www.sci99.com/',
    }
    if cookie.strip():
        headers['Cookie'] = cookie.strip()
    return headers


def _retryable(exc: BaseException) -> bool:
    """可退避重试的异常：传输层异常（连接失败/读写超时）与服务端 5xx。

    403/429 属限流或 IP 封禁，重试只会加重封禁，故不重试。
    """
    if isinstance(exc, httpx.TransportError):
        return True
    return isinstance(exc, httpx.HTTPStatusError) and exc.response.status_code >= 500


@retry(retry=retry_if_exception(_retryable),
       stop=stop_after_attempt(3),
       wait=wait_exponential(multiplier=2, min=3, max=20),
       reraise=True)
async def _get_html(client: httpx.AsyncClient, url: str, headers: dict) -> httpx.Response:
    """带退避重试的 GET（3 次，2→4→8 秒封顶 20 秒）；403/429 直接失败不做重试"""
    resp = await client.get(url, headers=headers)
    if resp.status_code in (403, 429):
        raise Sci99Error(
            f'卓创返回 {resp.status_code}（{url}）：疑似出口 IP 被限流或封禁，'
            f'请降低采集频率或联系卓创确认访问白名单')
    resp.raise_for_status()
    return resp


def extract_text(html: str) -> str:
    """HTML → 可见文本（去 script/style 与标签）"""
    return TAG_RE.sub(' ', SCRIPT_RE.sub(' ', html))


def parse_morning_links(html: str, base_url: str) -> list:
    """列表页 HTML → [(文章URL, 标题)]（标题含「氮气」+「早间」）"""
    text = extract_text(html)
    links = []
    for url, title in LINK_RE.findall(html):
        title = TAG_RE.sub('', title).strip()  # 锚文本可能嵌套 span/b 等标签
        if TITLE_RE.search(title):
            if url.startswith('/'):
                url = base_url.rstrip('/') + url
            links.append((url, title))
    # 去重保持顺序
    seen, unique = set(), []
    for url, title in links:
        if url not in seen:
            seen.add(url)
            unique.append((url, title))
    return unique


def parse_price_date(text: str, target: date_cls) -> date_cls | None:
    """表格价格日期：早间提示发布的是上一交易日收盘价，表头带「MM月DD日」
    （如『08月05日』）。年份取采集目标日所在年（跨年 1 月发布 12 月数据时
    以标题发布日月份小于表头月份判定回退一年）。"""
    m = _HEADER_DATE_RE.search(text)
    if not m:
        return None
    month, day = int(m.group(1)), int(m.group(2))
    year = target.year
    if month > target.month + 1:  # 表头月份远大于发布月 → 属于上一年 12 月数据
        year -= 1
    try:
        return date_cls(year, month, day)
    except ValueError:
        return None


def _norm(s: str) -> str:
    """可见文本归一：折叠空白、去首尾。"""
    return re.sub(r'\s+', ' ', s or '').strip()


def _extract_section(text: str, heading_re, end_marker: str | None = None) -> str:
    """截取小标题下方正文段：起于 heading 之后、止于下一个小标题（或尾部声明锚点/结尾）"""
    m = heading_re.search(text)
    if not m:
        return ''
    start = m.end()
    end = len(text)
    if end_marker:
        end_re = re.compile(r'\s*'.join(re.escape(c) for c in end_marker))
        m2 = end_re.search(text, start)
        if m2:
            end = m2.start()
    else:
        for marker in _TAIL_MARKERS:
            idx = text.find(marker, start)
            if idx != -1:
                end = min(end, idx)
    result = _norm(text[start:end]).lstrip('：:.。 ').strip()
    # 去掉段尾残留的下一节序号（如「… 3.」）
    return re.sub(r'\s*\d{1,2}\s*[.、]\s*$', '', result).strip()


def _extract_summary(text: str) -> str:
    """点评摘要：优先取 AI 摘要段（「内容由AI生成」前的最后一段）；缺失时回退取
    「关键因素」前含「液氮」的句子（best-effort，可为空）"""
    hit = _FACTOR_HEADING_RE.search(text)
    head = text[:hit.start()] if hit else text
    idx = head.find(_SUMMARY_TAIL_MARKER)
    if idx != -1:
        for line in reversed(head[:idx].split('\n')):
            s = _norm(line)
            if len(s) >= 8:
                return s
    summary = ''
    for sent in re.split(r'[。！？\n]', head):
        s = _norm(sent)
        if len(s) >= 8 and '液氮' in s:
            summary = s
    return summary


def _article_date(title: str, text: str, target: date_cls) -> date_cls:
    """文章日期：优先标题「（yyyyMMdd）」，其次表格价格日期，回退采集目标日"""
    m = _ARTICLE_DATE_RE.search(title or '')
    if m:
        try:
            return date_cls(int(m.group(1)), int(m.group(2)), int(m.group(3)))
        except ValueError:
            pass
    return parse_price_date(text, target) or target


def parse_commentary(text: str, target: date_cls, title: str = '') -> dict | None:
    """解析正文「2. 影响当期市场价格变化的关键因素」「3. 趋势预判」及行情点评摘要。
    两块文本均缺失时返回 None；返回 {comment_date, region, summary, factors, trend}。"""
    factors = _extract_section(text, _FACTOR_HEADING_RE, '趋势预判')
    trend = _extract_section(text, _TREND_HEADING_RE)
    if not factors and not trend:
        return None
    return {
        'comment_date': _article_date(title, text, target).isoformat(),
        'region': REGION,
        'summary': _extract_summary(text),
        'factors': factors,
        'trend': trend,
    }


def parse_markets(text: str) -> list[tuple[str, float, str]]:
    """解析「华东」区块逐市场价格行（2026-11 按用户样例图确认表结构：
    返回 [(市场名, 区间中值, 涨跌原文)]；价格区间需 ≥3 位数字，天然排除
    涨跌列的『0—0』『20—0』等小数字对。无市场行时返回空列表。"""
    idx = text.find(REGION)
    while idx != -1:
        section = text[idx + len(REGION):]
        ends = [section.find(h) for h in _REGION_SIBLINGS if section.find(h) != -1]
        end = min(ends) if ends else 400
        if end > 0:
            rows = []
            for m in _MARKET_ROW_RE.finditer(section[:end]):
                name = m.group(1).strip()
                low, high = float(m.group(2)), float(m.group(3))
                diff = (m.group(4) or '') + (f"~{m.group(5)}" if m.group(5) else '')
                rows.append((name, round((low + high) / 2, 2), diff))
            if rows:
                return rows
        idx = text.find(REGION, idx + 1)
    return []


def parse_article(html: str, url: str, target: date_cls,
                  title: str = '') -> tuple[list[QuoteEntry], dict | None]:
    """文章页 HTML → (华东区块逐市场 QuoteEntry 列表, 文章级点评/关键因素/趋势预判)；
    data_date 取表头价格日期；市场行/价格未解析出时抛 Sci99Error（计为该指标失败）"""
    text = extract_text(html)
    rows = parse_markets(text)
    if not rows:
        raise Sci99Error(f'未能在早间提示正文中解析出{REGION}各市场价格行 url={url}')
    price_date = parse_price_date(text, target) or target
    entries = [QuoteEntry(metric=METRIC, metric_name=METRIC_NAME, period='daily',
                          data_date=price_date.isoformat(), value=value, unit=UNIT,
                          region=REGION, subject=market,
                          raw={'article_url': url, 'market': market, 'diff': diff})
               for market, value, diff in rows]
    return entries, parse_commentary(text, target, title)


_TITLE_DATE_RE = re.compile(r'(\d{4})(\d{2})(\d{2})')


def _title_date(title: str) -> date_cls | None:
    """从标题「…（20261210）」解析文章日期；解析失败/非法返回 None"""
    m = _TITLE_DATE_RE.search(title or '')
    if not m:
        return None
    try:
        return date_cls(int(m.group(1)), int(m.group(2)), int(m.group(3)))
    except ValueError:
        return None


async def fetch_n2_morning(client: httpx.AsyncClient, cookie: str, base_url: str,
                          morning_url: str, target: date_cls
                          ) -> tuple[list[QuoteEntry], dict | None]:
    """抓当日氮气早间提示 → (QuoteEntry 列表(华东逐市场一条), 文章级点评/关键因素/趋势预判)；
    列表/正文/价格任一环节失败抛 Sci99Error"""
    resp = await _get_html(client, morning_url, _session_headers(cookie))
    content_type = resp.headers.get('content-type', '')
    if 'html' not in content_type.lower() and 'text' not in content_type.lower():
        raise Sci99Error(f'列表页返回非 HTML（登录态失效），请更新 SCI99_COOKIE '
                         f'content-type={content_type}')
    links = parse_morning_links(resp.text, base_url)
    if not links:
        raise Sci99Error(f'列表页未匹配到氮气早间提示文章 url={morning_url}（登录态或栏目路径需核对）')

    url, title = links[0]  # 栏目默认最新一篇在前
    for link_url, link_title in links:
        if _title_date(link_title) == target:
            url, title = link_url, link_title
            break
    else:
        log.warning('[sci99] 列表未匹配到 %s 当日期号文章，回退最新一篇《%s》', target, title)
    article = await _get_html(client, url, _session_headers(cookie))
    entries, commentary = parse_article(article.text, url, target, title)
    for e in entries:
        e.raw['article_title'] = title
    return entries, commentary


# ---- Playwright 自动登录（账号密码路径）----

# 登录成功判定：跳出登录页路由 或 拿到 auth 会话 cookie（SDK 中出现的键名）
_LOGIN_SUCCESS_COOKIE_RE = re.compile(r'auth', re.IGNORECASE)


def _cookies_to_header(cookies: list) -> str:
    """Playwright cookies → httpx Cookie 头（"k1=v1; k2=v2"）"""
    return '; '.join(f"{c['name']}={c['value']}" for c in cookies)


# 登录态续期水位：JWT 剩余有效期低于该值即尝试重新登录（无法重登时仅告警）
_TOKEN_RENEW_MARGIN_SECONDS = 3 * 86400


def _fmt_ts(epoch: float) -> str:
    """epoch 秒 → 本地时间字符串（仅用于日志/错误提示）"""
    return time.strftime('%Y-%m-%d %H:%M', time.localtime(epoch))


def _auth_token_expiry(cookies: list) -> float | None:
    """从 auth 会话 cookie 的 JWT 载荷读取 exp（秒级时间戳）；非 JWT/解析失败返回 None。

    卓创会话 cookie 的 expires 属性比 JWT 的 exp 长，服务端按 JWT exp 判定有效性，
    故以 JWT 载荷为准。
    """
    for c in cookies:
        if not _LOGIN_SUCCESS_COOKIE_RE.search(c.get('name', '')):
            continue
        parts = str(c.get('value', '')).split('.')
        if len(parts) < 2:
            continue
        payload = parts[1]
        payload += '=' * (-len(payload) % 4)
        try:
            exp = json.loads(base64.urlsafe_b64decode(payload)).get('exp')
        except Exception:
            continue
        if isinstance(exp, (int, float)):
            return float(exp)
    return None


def _login_sync(username: str, password: str, login_url: str, storage_file: str) -> str:
    """同步执行 Playwright 登录（在线程池中跑）→ Cookie 头字符串；失败抛 Sci99Error"""
    try:
        from playwright.sync_api import sync_playwright
    except ImportError as exc:
        raise Sci99Error('未安装 playwright，无法账号密码登录（pip install playwright '
                         '&& playwright install chromium），或改用 SCI99_COOKIE') from exc

    storage_path = Path(storage_file)
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        try:
            # 已有登录态：复用（持久化 Storage State，避免频繁重登）；复用前校验 JWT 有效期，
            # 过期/临期（<3 天）时按需重新登录或醒目告警（避免静默拿到失效 cookie）
            if storage_path.exists():
                ctx = browser.new_context(storage_state=str(storage_path))
                cookies = ctx.cookies()
                if cookies and any(_LOGIN_SUCCESS_COOKIE_RE.search(c['name'])
                                   for c in cookies):
                    expiry = _auth_token_expiry(cookies)
                    remaining = expiry - time.time() if expiry else None
                    can_relogin = bool(username and password)
                    if remaining is None:
                        log.info('[sci99] 复用持久化登录态 %s（%d 个 cookie）',
                                 storage_path, len(cookies))
                        return _cookies_to_header(cookies)
                    if remaining <= 0:
                        if not can_relogin:
                            raise Sci99Error(
                                f'卓创登录态已过期（{_fmt_ts(expiry)}），请重新登录刷新 '
                                f'{storage_path} 或改用 SCI99_COOKIE')
                        log.warning('[sci99] 持久化登录态已过期（%s），改用账号密码重新登录',
                                    _fmt_ts(expiry))
                    elif remaining <= _TOKEN_RENEW_MARGIN_SECONDS:
                        if not can_relogin:
                            log.warning('[sci99] 持久化登录态将于 %.1f 天后过期（%s），'
                                        '未配置账号密码无法自动续期，请及时手动刷新登录态',
                                        remaining / 86400, _fmt_ts(expiry))
                            return _cookies_to_header(cookies)
                        log.warning('[sci99] 持久化登录态将于 %.1f 天后过期，提前重新登录',
                                    remaining / 86400)
                    else:
                        log.info('[sci99] 复用持久化登录态 %s（%d 个 cookie，剩余 %.1f 天）',
                                 storage_path, len(cookies), remaining / 86400)
                        return _cookies_to_header(cookies)
                ctx.close()  # 无有效会话 / 已过期 / 临期（可自动登录）→ 走重新登录

            ctx = browser.new_context(user_agent=_BROWSER_UA)
            page = ctx.new_page()
            page.goto(login_url, wait_until='domcontentloaded', timeout=40000)
            page.wait_for_timeout(3000)
            # 默认 tab 是手机验证码登录，切换到账号密码登录
            page.get_by_text('账号密码登录', exact=True).first.click()
            page.wait_for_timeout(1000)
            page.get_by_placeholder('请输入账号').fill(username)
            page.get_by_placeholder('请输入密码').fill(password)
            # 用户协议勾选框（存在则勾选）
            checkbox = page.locator('.el-checkbox__original')
            if checkbox.count() > 0 and not checkbox.first.is_checked():
                page.locator('.el-checkbox__inner').first.click()
                page.wait_for_timeout(300)
            page.get_by_role('button', name='登录').click()

            # 等待登录成功：跳出登录页或出现 auth cookie（最长 15 秒）
            logged_in = False
            for _ in range(30):
                page.wait_for_timeout(500)
                if '#/login' not in page.url:
                    logged_in = True
                    break
                cookies = ctx.cookies()
                if any(_LOGIN_SUCCESS_COOKIE_RE.search(c['name']) for c in cookies):
                    logged_in = True
                    break
            if not logged_in:
                tips = page.eval_on_selector_all(
                    '.el-message, .el-form-item__error, [class*=tips]',
                    "els => els.map(e => (e.textContent||'').trim()).filter(t => t)")
                raise Sci99Error(f'卓创账号密码登录未成功（可能有滑块验证码/账号密码错误）'
                                 f' 提示={tips[:3]}')
            storage_path.parent.mkdir(parents=True, exist_ok=True)
            ctx.storage_state(path=str(storage_path))
            cookies = ctx.cookies()
            log.info('[sci99] 登录成功，登录态已持久化到 %s（%d 个 cookie）',
                     storage_path, len(cookies))
            return _cookies_to_header(cookies)
        finally:
            browser.close()


async def login_cookie(username: str, password: str,
                       login_url: str = SCI99_LOGIN_URL,
                       storage_file: str = SCI99_STORAGE_FILE) -> str:
    """账号密码 Playwright 登录 → Cookie 头字符串（登录态持久化复用）；失败抛 Sci99Error"""
    return await asyncio.to_thread(_login_sync, username, password,
                                   login_url, storage_file)
