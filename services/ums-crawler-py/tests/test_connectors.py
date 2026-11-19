"""黄金样本回归测试（手册6.2节）：用历史保存的真实页面做纯解析断言，不发请求。
样本来源：2026-09-18 从各信源真实抓取保存于 tests/fixtures/；
INT-01/INT-03 样本更新于 2026-11-17（curl/Playwright 通道联调快照）。"""
import asyncio

import pytest

from connectors.web_page import WebPageConnector
from tests.conftest import load_fixture, load_selector_config


def make_connector(source_code):
    return WebPageConnector(load_selector_config(source_code))


# ---------- 列表页解析 ----------

def test_cn01_list_parses_items():
    conn = make_connector('CN-01')
    refs = conn._parse_list_html(load_fixture('CN-01_list.html'),
                                 load_selector_config('CN-01')['entry_url'])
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
    assert cfg['entry_url'].rstrip('/').endswith('/premium'), 'M-07 入口应为 /premium/ 订阅栏目'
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
