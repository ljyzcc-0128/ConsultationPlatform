"""黄金样本回归测试（手册6.2节）：用历史保存的真实页面做纯解析断言，不发请求。
样本来源：2026-09-18 从各信源真实抓取保存于 tests/fixtures/；
INT-01/INT-03 样本更新于 2026-11-17（curl/Playwright 通道联调快照）。"""
import asyncio

import pytest

from connectors.base import ItemRef
from connectors.spg_connect import SpgConnectConnector
from connectors.web_page import WebPageConnector
from tests.conftest import load_fixture, load_selector_config


def make_connector(source_code):
    return WebPageConnector(load_selector_config(source_code))


# ---------- 列表页解析 ----------

def test_cn01_list_parses_items():
    conn = make_connector('CN-01')
    cfg = load_selector_config('CN-01')
    entry = (cfg.get('entry_urls') or [cfg['entry_url']])[0]
    refs = conn._parse_list_html(load_fixture('CN-01_list.html'), entry)
    assert len(refs) >= 10, 'CN-01 列表解析条目异常'
    assert all(ref.detail_url.startswith('https://www.escn.com.cn/news/show-') for ref in refs)
    assert refs[0].list_title, 'CN-01 标题提取为空'


def test_cn02_list_parses_items_with_date():
    conn = make_connector('CN-02')
    entry = load_selector_config('CN-02')['entry_url']
    refs = conn._parse_list_html(load_fixture('CN-02_list.html'), entry)
    assert len(refs) >= 10, 'CN-02 列表解析条目异常'
    assert all('/article/' in ref.detail_url for ref in refs)
    dated = [r for r in refs if r.list_publish_time]
    assert dated, 'CN-02 列表日期未解析（div.time16）'


def test_int01_list_excludes_trendline():
    conn = make_connector('INT-01')
    entry = load_selector_config('INT-01')['entry_url']
    refs = conn._parse_list_html(load_fixture('INT-01_list.html'), entry)
    assert len(refs) >= 10, 'INT-01 列表解析条目异常（curl 快照应有 26 条）'
    assert all(ref.detail_url.startswith('https://www.utilitydive.com/news/') for ref in refs)
    assert not any('trendline' in ref.detail_url for ref in refs), '排除规则未生效'


def test_int03_list_inline_items():
    """INT-03 eszoneo：inline_items 摘要级条目（无公开详情页，2026-11-17 联调结论）"""
    conn = make_connector('INT-03')
    entry = load_selector_config('INT-03')['entry_url']
    refs = conn._parse_list_html(load_fixture('INT-03_list.html'), entry)
    assert len(refs) >= 10, 'INT-03 列表解析条目异常（渲染快照应有 15 条卡片）'
    assert all(ref.detail_url.startswith(entry) and '#inline-' in ref.detail_url for ref in refs)
    assert all(ref.list_title for ref in refs), 'INT-03 标题提取为空'
    assert all(ref.list_body for ref in refs), 'INT-03 摘要正文（content_sim）提取为空'
    dated = [r for r in refs if r.list_publish_time]
    assert dated, 'INT-03 列表日期未解析（2026.11.06 点分隔格式）'
    assert dated[0].list_publish_time.year == 2026


def test_int03_inline_fetch_detail_without_request():
    """inline 条目 fetch_detail 不发请求直接成稿（list_body 复用）"""
    conn = make_connector('INT-03')
    entry = load_selector_config('INT-03')['entry_url']
    refs = conn._parse_list_html(load_fixture('INT-03_list.html'), entry)
    assert refs
    draft = asyncio.run(conn.fetch_detail(refs[0]))
    assert draft.title == refs[0].list_title
    assert draft.body == refs[0].list_body
    assert draft.original_url == refs[0].detail_url
    assert draft.publish_time == refs[0].list_publish_time


def test_p20_list_parses_items():
    """P-20 SPE 报告出版物（2026-11-18 联调快照）：div.publication 20 条，三类详情链接"""
    conn = make_connector('P-20')
    entry = load_selector_config('P-20')['entry_url']
    refs = conn._parse_list_html(load_fixture('P-20_list.html'), entry)
    assert len(refs) >= 15, 'P-20 列表解析条目异常（渲染快照应有 20 条报告卡片）'
    assert all(ref.detail_url.startswith('https://www.solarpowereurope.org/') for ref in refs)
    kinds = {ref.detail_url.split('solarpowereurope.org/')[1].split('/')[0] for ref in refs}
    assert kinds & {'advocacy', 'insights'}, '三类详情链接（advocacy/insights）均未出现'
    assert all(ref.list_title for ref in refs), 'P-20 标题提取为空'
    dated = [r for r in refs if r.list_publish_time]
    assert dated, 'P-20 列表日期未解析（"12 November 2026" 格式）'
    assert dated[0].list_publish_time.year == 2026


def test_p20_detail_parses():
    """P-20 详情（2026-11-18 SSR 快照）：h1 + c-text-full-width__content + 日期"""
    conn = make_connector('P-20')
    result = conn._parse_detail_html(
        load_fixture('P-20_detail.html'),
        'https://www.solarpowereurope.org/advocacy/position-papers/supporting-europe-in-reaching-its-200-gw-storage-goal-for-2030')
    assert result.title, 'P-20 详情标题提取为空'
    assert '200 GW' in result.title or 'storage' in result.title.lower(), 'P-20 标题内容异常'
    assert result.body and len(result.body) > 100, 'P-20 正文（c-text-full-width__content）提取异常'
    assert result.publish_time is not None, 'P-20 详情日期解析失败（specialTitle__subtitle）'
    assert result.publish_time.year == 2026


def test_m07_premium_yaml_ready():
    """M-07 ESN Premium：yaml 预置可加载，详情选择器复用 INT-02 WordPress 同构（用免费站详情快照驱动验证）"""
    conn = make_connector('M-07')
    cfg = load_selector_config('M-07')
    assert '/premium/' in cfg['entry_url'], 'M-07 入口应为 /premium/ Premium 内容库栏目'
    assert '/premium/signup' in cfg['exclude_link_patterns'], 'premium 注册页排除规则缺失'
    result = conn._parse_detail_html(
        load_fixture('INT-02_detail.html'), 'https://www.energy-storage.news/premium/x/')
    assert result.title, 'M-07 预置详情选择器（h1 + elementor 正文）在 WordPress 同构快照上解析为空'
    assert result.body and len(result.body) > 100, 'M-07 正文选择器异常'
    assert result.publish_time is not None, 'M-07 日期选择器异常（time[datetime]）'


# ---------- 详情页解析（标题/正文/发布时间，手册6.2断言口径） ----------

@pytest.mark.parametrize('source_code,fixture', [
    ('CN-01', 'CN-01_detail.html'),
    ('CN-02', 'CN-02_detail.html'),
    ('INT-01', 'INT-01_detail.html'),
    ('INT-02', 'INT-02_detail.html'),
])
def test_golden_sample_detail_still_parses(source_code, fixture):
    conn = make_connector(source_code)
    result = conn._parse_detail_html(load_fixture(fixture), 'https://example.com/detail')
    assert result.title, f'{source_code} 标题提取为空,选择器可能已失效'
    assert result.body and len(result.body) > 100, f'{source_code} 正文提取异常'
    assert result.original_url == 'https://example.com/detail'


def test_cn02_detail_publish_time():
    conn = make_connector('CN-02')
    result = conn._parse_detail_html(load_fixture('CN-02_detail.html'), 'https://www.gdshe.org/article/28309.html')
    assert result.publish_time is not None, 'CN-02 发布时间解析失败'
    assert result.publish_time.year == 2026


def test_int01_detail_parses():
    """INT-01 详情（2026-11-17 curl 快照）：h1.display-heading-04 标题 + JSON-LD 日期兜底"""
    conn = make_connector('INT-01')
    result = conn._parse_detail_html(load_fixture('INT-01_detail.html'),
                                      'https://www.utilitydive.com/news/example/123/')
    assert result.title, 'INT-01 详情标题提取为空'
    assert 'newsletter' not in result.title.lower(), '首个 h1 为 newsletter 勘误，选择器未生效'
    assert result.body and len(result.body) > 100, 'INT-01 正文（article-body）提取异常'
    assert result.publish_time is not None, 'INT-01 发布时间解析失败（JSON-LD datePublished 兜底）'
    assert result.publish_time.year == 2026 and result.publish_time.month == 11


def test_int02_detail_publish_time_utc():
    conn = make_connector('INT-02')
    result = conn._parse_detail_html(
        load_fixture('INT-02_detail.html'), 'https://www.energy-storage.news/x/')
    assert result.publish_time is not None and result.publish_time.tzinfo is not None
    assert result.publish_time.utcoffset().total_seconds() == 0, '发布时间应为 UTC'


# ---------- 公开 PDF 报告正文抽取（2026-12 决策：公开可下载 PDF 入正文库） ----------

def _build_minimal_pdf(text: str) -> bytes:
    """构造最小可用 ASCII PDF，供 PDF 正文抽取回归测试使用（不依赖外部二进制样本）"""
    import io
    objs = [
        b'<< /Type /Catalog /Pages 2 0 R >>',
        b'<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
        b'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R '
        b'/Resources << /Font << /F1 5 0 R >> >> >>',
    ]
    body = ('BT /F1 18 Tf 72 720 Td (' + text + ') Tj ET').encode()
    objs.append(b'<< /Length ' + str(len(body)).encode() + b' >>\nstream\n' + body + b'\nendstream')
    objs.append(b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>')
    out = io.BytesIO()
    out.write(b'%PDF-1.4\n')
    offsets = []
    for i, obj in enumerate(objs, start=1):
        offsets.append(out.tell())
        out.write(str(i).encode() + b' 0 obj\n' + obj + b'\nendobj\n')
    xref_pos = out.tell()
    out.write(b'xref\n0 ' + str(len(objs) + 1).encode() + b'\n0000000000 65535 f \n')
    for off in offsets:
        out.write(('%010d 00000 n \n' % off).encode())
    out.write(b'trailer\n<< /Size ' + str(len(objs) + 1).encode() + b' /Root 1 0 R >>\n'
              b'startxref\n' + str(xref_pos).encode() + b'\n%%EOF')
    return out.getvalue()


def test_pdf_detection_and_text_extraction():
    """PDF 识别（content-type / .pdf 后缀）与 pypdf 正文抽取"""
    from connectors.web_page import WebPageConnector
    data = _build_minimal_pdf('BESS Market Outlook 2026 pipeline 120GWh')
    assert WebPageConnector._is_pdf('application/pdf', 'https://x/y')
    assert WebPageConnector._is_pdf('text/html', 'https://x/report.pdf')
    assert not WebPageConnector._is_pdf('text/html', 'https://x/news/1')
    text = WebPageConnector._pdf_extract_text(data)
    assert 'BESS Market Outlook' in text and '120GWh' in text


def test_finalize_page_splits_pdf_and_html():
    """_finalize_page：%PDF 魔数走抽取，HTML 走文本解码（curl 无 content-type 场景）"""
    from connectors.web_page import WebPageConnector
    conn = WebPageConnector({'source_code': 'T-PDF', 'language': 'en'})
    pdf_page = conn._finalize_page(_build_minimal_pdf('Storage Report 2026'))
    assert pdf_page.is_pdf is True and 'Storage Report' in pdf_page.text
    html_page = conn._finalize_page(b'<html><body>hi</body></html>')
    assert html_page.is_pdf is False and '<html>' in html_page.text


def test_draft_from_pdf_reuses_list_metadata():
    """PDF 详情成稿：标题/日期沿用列表条目，正文取抽取文本"""
    from connectors.base import ItemRef
    conn = WebPageConnector({'source_code': 'T-PDF', 'language': 'en'})
    ref = ItemRef(source_code='T-PDF', detail_url='https://example.com/r.pdf',
                  list_title='Q1 2026 Storage Market Report')
    draft = conn._draft_from_pdf('第 1 段\n\n第 2 段', ref)
    assert draft.title == 'Q1 2026 Storage Market Report'
    assert draft.body == '第 1 段\n第 2 段'
    assert draft.original_url == 'https://example.com/r.pdf'


# ---------- 信源批次六（2026-12-07）：P-07/09/10/15/16/18 ----------

BATCH6_SOURCES = ['P-07', 'P-10', 'P-15', 'P-16', 'P-18']  # P-09 已升级为会员 API 连接器（见下）


@pytest.mark.parametrize('source_code', BATCH6_SOURCES)
def test_batch6_yaml_loadable(source_code):
    """6 个新增信源选择器 yaml 均可加载且结构完整（占位源亦须通过，便于后续启用）"""
    cfg = load_selector_config(source_code)
    assert cfg['source_code'] == source_code
    assert cfg['fetch_method'] == 'WEB' and cfg['entry_url']
    assert cfg.get('title_selectors') and cfg.get('body_selectors')
    make_connector(source_code)  # 选择器结构可实例化


def test_p09_yaml_loadable():
    """P-09（S&P Global Connect）：会员 API 连接器配置结构完整、可实例化"""
    cfg = load_selector_config('P-09')
    assert cfg['source_code'] == 'P-09'
    assert cfg['fetch_method'] == 'API' and cfg.get('connector') == 'spg_connect'
    assert cfg.get('streams'), 'P-09 需配置抓取的文档流'
    SpgConnectConnector(cfg)  # 构造期不依赖会话文件（惰性读 cookie）


def test_p09_path_authed():
    """P-09 自动登录成功判定：path 进入 /gpe/ 才算成功，query 中的 encoded callingUrl 不误判"""
    from connectors.spg_login import path_authed
    assert path_authed('https://connect.spglobal.com/gpe/clean-energy-tech/dashboard/x')
    # 未登录跳转页：/login 路径，query 内含 encoded %2fgpe%2f，不得误判
    assert not path_authed(
        'https://connect.spglobal.com/login?callingUrl=https%3a%2f%2fconnect.spglobal.com'
        '%2fgpe%2fclean-energy-tech%2fdashboard%2fcetbatteriesstorage')
    assert not path_authed('')
    assert not path_authed(None)


def test_p09_auto_login_gating(monkeypatch):
    """P-09 自动登录门控：凭据齐全才可用；relogin_with_alert 失败时告警并返回 False 不抛"""
    import connectors.spg_login as m
    monkeypatch.setattr(m, 'SPG_USERNAME', 'user')
    monkeypatch.setattr(m, 'SPG_PASSWORD', 'pass')
    assert m.auto_login_available()
    monkeypatch.setattr(m, 'SPG_PASSWORD', '')
    assert not m.auto_login_available()
    # ensure_logged_in 未配置凭据时直接抛 SpgLoginError
    import asyncio
    try:
        asyncio.run(m.ensure_logged_in())
        raise AssertionError('未配置凭据应抛 SpgLoginError')
    except m.SpgLoginError:
        pass


def test_p09_parse_search_response():
    """P-09 列表解析：/search/v2/documents 响应 → ItemRef（纯解析，不发请求）"""
    data = {'documents': [
        {'documentKey': {'source': 'phoenix', 'sourceId': 6328916},
         'title': 'Clean Power Project Pipeline Tracker: November 2026',
         'publishedDate': '2026-11-25T00:00:00Z'},
        {'documentKey': {'source': 'phoenix', 'sourceId': 6333676},
         'title': 'Key takeaways from RE+ North America 2026',
         'publishedDate': '2026-12-02T00:00:00Z'},
        {'documentKey': {}, 'title': '无 key 条目应跳过'},
    ]}
    refs = SpgConnectConnector._parse_search_response(data)
    assert len(refs) == 2 and all(r.detail_url and r.list_title for r in refs)
    assert refs[0].detail_url == 'https://connect.spglobal.com/document/show/phoenix/6328916'
    assert refs[0].list_publish_time is not None


def test_p09_build_draft():
    """P-09 详情解析：/masterviewer-api/v1/Document 的 document → RawItemDraft（纯解析）"""
    ref = ItemRef(source_code='P-09',
                  detail_url='https://connect.spglobal.com/document/show/phoenix/6328916',
                  list_title='兜底标题')
    doc = {
        'metaData': {'title': 'Clean Power Project Pipeline Tracker: November 2026',
                     'publishDate': '25 Nov 2026'},
        'authors': [{'name': 'Paula Perez'}, {'name': 'John Doe'}],
        'html': '<div class="phx-topic"><h1>全球在建洁净电力 6.63 TW</h1>'
                '<p><b>Key messages:</b></p><ul><li>十月新增 42 GW</li></ul></div>',
    }
    draft = SpgConnectConnector(load_selector_config('P-09'))._build_draft(doc, ref)
    assert draft.title.startswith('Clean Power Project')
    assert draft.body and '6.63 TW' in draft.body and '42 GW' in draft.body
    assert draft.author == 'Paula Perez, John Doe'
    assert draft.publish_time is not None
    assert draft.original_url == ref.detail_url



def test_p18_list_golden_sample():
    """P-18 报告列表：整卡锚点 + h3 标题解析（黄金样本 2026-12-07 curl 快照）"""
    cfg = load_selector_config('P-18')
    refs = make_connector('P-18')._parse_list_html(load_fixture('P-18_list.html'), cfg['entry_url'])
    assert len(refs) >= 10, 'P-18 列表卡片解析不足（选择器可能失效）'
    assert all(r.list_title and r.detail_url for r in refs[:10])
    assert refs[0].detail_url.startswith('https://marketresearch.solarmedia.co.uk/reports/')


def test_p18_detail_golden_sample():
    """P-18 报告详情：h1 标题 + informa-text-content-module 正文提取"""
    result = make_connector('P-18')._parse_detail_html(
        load_fixture('P-18_detail.html'),
        'https://marketresearch.solarmedia.co.uk/reports/pv-invertertech-bankability-ratings-report/')
    assert result.title, 'P-18 详情标题提取为空'
    assert result.body and len(result.body) > 100, 'P-18 正文提取异常'


# ---------- 信源批次七（2026-12-07）：P0 一手源 CN-11 政府采购 / CN-12 发改委政策 ----------

BATCH7_SOURCES = ['CN-11', 'CN-12']


@pytest.mark.parametrize('source_code', BATCH7_SOURCES)
def test_batch7_yaml_loadable(source_code):
    """P0 新增信源选择器 yaml 均可加载且结构完整"""
    cfg = load_selector_config(source_code)
    assert cfg['source_code'] == source_code
    assert cfg['fetch_method'] == 'WEB' and cfg['entry_url']
    assert cfg.get('title_selectors') and cfg.get('body_selectors')
    make_connector(source_code)  # 选择器结构可实例化


def test_cn11_list_golden_sample():
    """CN-11 中标公告列表（2026-12-07 curl 快照）：ul.c_list_bid > li，首个 <em> 为发布时间"""
    cfg = load_selector_config('CN-11')
    refs = make_connector('CN-11')._parse_list_html(load_fixture('CN-11_list.html'), cfg['entry_url'])
    assert len(refs) >= 5, 'CN-11 列表解析条目异常（选择器可能失效）'
    assert all(r.list_title for r in refs), 'CN-11 标题提取为空'
    assert all('/cggg/' in r.detail_url for r in refs), 'CN-11 详情链接异常'
    dated = [r for r in refs if r.list_publish_time]
    assert dated and dated[0].list_publish_time.year == 2026, 'CN-11 列表日期未解析（em 发布时间）'


def test_cn11_detail_golden_sample():
    """CN-11 中标公告详情：h2 标题 + vF_detail_content 正文 + #pubTime 日期 + 表格结构化"""
    result = make_connector('CN-11')._parse_detail_html(
        load_fixture('CN-11_detail.html'),
        'http://www.ccgp.gov.cn/cggg/zygg/zbgg/202612/t20261207_27825530.htm')
    assert result.title, 'CN-11 详情标题提取为空（div.vF_detail_header h2）'
    assert result.body and len(result.body) > 100, 'CN-11 正文（vF_detail_content）提取异常'
    assert '[表格]' in result.body, 'CN-11 标的信息表格未结构化（table_selectors 未生效）'
    assert result.publish_time is not None and result.publish_time.year == 2026, \
        'CN-11 发布时间解析失败（#pubTime）'


def test_cn12_list_golden_sample():
    """CN-12 发改委列表（2026-12-07 curl 快照）：ul.u-list > li，须规避 popbox 嵌套 li"""
    cfg = load_selector_config('CN-12')
    refs = make_connector('CN-12')._parse_list_html(load_fixture('CN-12_list.html'), cfg['entry_url'])
    assert len(refs) >= 5, 'CN-12 列表解析条目异常（选择器可能失效）'
    assert all(r.list_title for r in refs), 'CN-12 标题提取为空'
    assert not any('/jd/' in r.detail_url for r in refs), 'CN-12 误匹配到 popbox 内"相关解读"嵌套 li'
    dated = [r for r in refs if r.list_publish_time]
    assert dated and dated[0].list_publish_time.year == 2026, 'CN-12 列表日期未解析（收尾 span）'


def test_cn12_detail_golden_sample():
    """CN-12 政策详情：meta 标题/日期 + TRS_Editor 正文 + 附件（PDF/OFD）链接识别"""
    conn = make_connector('CN-12')
    result = conn._parse_detail_html(
        load_fixture('CN-12_detail.html'),
        'https://www.ndrc.gov.cn/xxgk/zcfb/tz/202612/t20261201_1409184.html')
    assert result.title and '虚拟电厂' in result.title, 'CN-12 标题提取异常（meta ArticleTitle）'
    assert result.body and len(result.body) > 100, 'CN-12 正文（TRS_Editor）提取异常'
    assert result.publish_time is not None and result.publish_time.year == 2026, \
        'CN-12 发布时间解析失败（meta PubDate）'
    atts = conn._parse_attachment_links(
        load_fixture('CN-12_detail.html'),
        'https://www.ndrc.gov.cn/xxgk/zcfb/tz/202612/t20261201_1409184.html')
    # 排期 #20：CN-12 attachment_extensions 增加 .ofd，附件链接应同时识别 .pdf 与 .ofd
    assert atts and all(u.endswith(('.pdf', '.ofd')) for u in atts), 'CN-12 附件链接识别异常'
    assert any('P020261201566463383756.pdf' in u for u in atts)
    assert any(u.endswith('.ofd') for u in atts), 'CN-12 .ofd 版式附件链接未识别'


# ---------- 表格/附件能力（2026-12-07）：纯解析单元断言，不发请求 ----------

def test_tables_to_text_structures_rows():
    """table_selectors：<table> → '单元格 | 单元格' 行文本（保行列语义）"""
    from connectors.web_page import WebPageConnector
    conn = WebPageConnector({'source_code': 'T-TBL', 'table_selectors': ['table']})
    from parsel import Selector
    html = ('<table><tr><td>序号</td><td>名称</td><td>金额</td></tr>'
            '<tr><td>1</td><td>储能系统</td><td>47.5万元</td></tr></table>')
    out = conn._tables_to_text(Selector(text=html))
    assert out and out.startswith('[表格]')
    assert '序号 | 名称 | 金额' in out
    assert '1 | 储能系统 | 47.5万元' in out


def test_parse_attachment_links_filters_by_extension():
    """follow_attachments：按扩展名过滤附件链接（默认仅 pdf/csv/tsv/txt）"""
    from connectors.web_page import WebPageConnector
    conn = WebPageConnector({'source_code': 'T-ATT', 'follow_attachments': True})
    html = ('<div class="attachment"><a href="./P020.pdf">指引.pdf</a>'
            '<a href="./P020.ofd">指引.ofd</a>'
            '<a href="./data.csv">数据.csv</a>'
            '<a href="/news/123.html">正文</a></div>')
    urls = conn._parse_attachment_links(html, 'https://www.ndrc.gov.cn/xxgk/zcfb/tz/202612/x.html')
    assert len(urls) == 2, '默认扩展名过滤异常（应保留 pdf+csv、剔除 ofd/html）'
    assert urls[0].endswith('P020.pdf') and urls[1].endswith('data.csv')


def test_attachment_extensions_respected():
    """attachment_extensions 自定义时按配置过滤（.ofd 亦不解析为文本）"""
    from connectors.web_page import WebPageConnector
    conn = WebPageConnector({'source_code': 'T-ATT2', 'follow_attachments': True,
                             'attachment_extensions': ['.xlsx'], 'max_attachments': 1})
    html = '<a href="./a.xlsx">表格.xlsx</a><a href="./b.pdf">文件.pdf</a>'
    urls = conn._parse_attachment_links(html, 'https://x.gov.cn/l/')
    assert len(urls) == 1 and urls[0].endswith('a.xlsx')


def test_page_url_template_builds_index_pages():
    """next_page_url_template：按 {page} 占位对 base_entry 归一出 index_N 页址（历史回填）"""
    from connectors.web_page import WebPageConnector
    conn = WebPageConnector({'source_code': 'T-PG', 'pagination': True,
                             'next_page_url_template': 'index_{page}.html'})
    base = 'https://www.ndrc.gov.cn/xxgk/zcfb/tz/'
    assert conn._page_url(base, 1, '', '') == base + 'index_1.html'
    assert conn._page_url(base, 3, '', '') == base + 'index_3.html'


@pytest.mark.parametrize('source_code', BATCH7_SOURCES)
def test_batch7_pagination_enabled(source_code):
    """P0 新增信源启用模板分页（供 extractRange 历史回填）"""
    cfg = load_selector_config(source_code)
    assert cfg.get('pagination') is True and cfg.get('next_page_url_template'), \
        f'{source_code} 未配置模板分页，历史回填将止步首页'


# ---------- §8.3.2 契约扩展：tables/attachments 结构化独立字段 ----------

def test_tables_structured_headers_and_rows():
    """_tables_structured：<th> 首行 → headers，其余 → rows（供独立字段入库）"""
    from connectors.web_page import WebPageConnector
    from parsel import Selector
    conn = WebPageConnector({'source_code': 'T-TBL', 'table_selectors': ['table']})
    html = ('<table><tr><th>序号</th><th>名称</th><th>金额</th></tr>'
            '<tr><td>1</td><td>储能系统</td><td>47.5万元</td></tr></table>')
    tables = conn._tables_structured(Selector(text=html))
    assert len(tables) == 1
    assert tables[0]['headers'] == ['序号', '名称', '金额']
    assert tables[0]['rows'] == [['1', '储能系统', '47.5万元']]


def test_tables_structured_absent_when_no_selector():
    """未配置 table_selectors 时无结构化表格（保持既有信源零影响）"""
    from connectors.web_page import WebPageConnector
    from parsel import Selector
    conn = WebPageConnector({'source_code': 'T-NoTBL'})
    assert conn._tables_structured(Selector(text='<table><tr><td>a</td></tr></table>')) == []


def test_cn11_detail_structured_tables():
    """CN-11 详情表格同时产出结构化字段 tables（§8.3.2 独立字段）与正文 [表格] 文本"""
    result = make_connector('CN-11')._parse_detail_html(
        load_fixture('CN-11_detail.html'),
        'http://www.ccgp.gov.cn/cggg/zygg/zbgg/202612/t20261207_27825530.htm')
    assert result.tables, 'CN-11 详情未产出结构化表格'
    assert any(t['rows'] or t['headers'] for t in result.tables), 'CN-11 结构化表格为空'
    assert '[表格]' in result.body, '正文 [表格] 文本回归'


def test_item_dict_serializes_tables_and_attachments():
    """_item_dict：结构化字段随 item 推送；无数据时置 null（避免空数组落库）"""
    from datetime import datetime, timezone
    from connectors.base import RawItemDraft
    from runner import _item_dict
    draft = RawItemDraft(
        source_code='CN-11', title='t', body='b', author=None,
        publish_time=datetime(2026, 12, 7, tzinfo=timezone.utc),
        original_url='https://x/y', language='zh-CN',
        tables=[{'headers': ['a'], 'rows': [['1']]}],
        attachments=[{'name': 'x.pdf', 'url': 'https://x/x.pdf', 'ext': 'pdf', 'text': '正文'}])
    item = _item_dict(draft)
    assert item['tables'] == [{'headers': ['a'], 'rows': [['1']]}]
    assert item['attachments'][0]['name'] == 'x.pdf' and item['attachments'][0]['ext'] == 'pdf'

    plain = _item_dict(RawItemDraft(
        source_code='CN-01', title='t', body='b', author=None, publish_time=None,
        original_url='https://x/y', language='zh-CN'))
    assert plain['tables'] is None and plain['attachments'] is None
