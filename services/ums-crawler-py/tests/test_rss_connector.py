"""RSS/XML 连接器单测（离线，不发真实请求）：
- 用 2026-12-14 抓取保存的 INT-14 Nord Pool 真实 RSS 快照驱动解析；
- 合成 Atom / content:encoded 片段覆盖命名空间与全文优先级；
- build_connector 路由（fetch_method RSS/XML、显式 connector: rss）。"""
import asyncio

import pytest

from connectors.registry import build_connector
from connectors.rss import RssConnector
from tests.conftest import load_fixture, load_selector_config


def test_int14_feed_parses_items():
    """INT-14 Nord Pool 真实 RSS 快照：25 条 item，标题/链接/日期/正文齐全"""
    items = RssConnector._parse_items(load_fixture('INT-14_feed.xml'))
    assert len(items) == 25, 'INT-14 RSS 条目应为 25 条'
    first = items[0]
    assert first['title'] and 'Nord Pool' in first['title']
    assert first['link'].startswith('https://www.nordpoolgroup.com/')
    assert first['date'] is not None and first['date'].year == 2026
    # description 为 HTML 全文：应剔除标签、保留段落换行
    assert first['body'] and '<p>' not in first['body'] and '\n' in first['body']
    assert "Expanding Nord Pool" in first['body']


def test_int14_yaml_routes_to_rss_connector():
    """INT-14 yaml 配置完整且经 registry 构造为 RssConnector（body_from_feed=true）"""
    cfg = load_selector_config('INT-14')
    assert cfg['fetch_method'] == 'RSS'
    assert cfg.get('feed_url', '').endswith('/Rss/')
    assert cfg.get('body_from_feed') is True
    assert isinstance(build_connector(cfg), RssConnector)


def test_build_connector_routes_rss_and_xml():
    """fetch_method=RSS/XML 与显式 connector=rss 均路由到 RssConnector"""
    assert isinstance(build_connector({'source_code': 'T', 'fetch_method': 'RSS'}), RssConnector)
    assert isinstance(build_connector({'source_code': 'T', 'fetch_method': 'XML'}), RssConnector)
    assert isinstance(build_connector({'source_code': 'T', 'connector': 'rss'}), RssConnector)


def test_body_from_feed_detail_without_request():
    """body_from_feed=true：feed 正文直接成稿，fetch_detail 不发请求"""
    cfg = load_selector_config('INT-14')
    conn = RssConnector(cfg)
    item = RssConnector._parse_items(load_fixture('INT-14_feed.xml'))[0]
    ref = conn._to_ref(item, cfg['feed_url'])
    assert ref is not None and ref.list_body, 'body_from_feed 未把 feed 正文写入 list_body'
    draft = asyncio.run(conn.fetch_detail(ref))
    assert draft.title == ref.list_title
    assert draft.body == ref.list_body
    assert draft.original_url == ref.detail_url
    assert draft.publish_time == ref.list_publish_time


def test_default_keeps_list_body_empty_for_detail_fetch():
    """默认（无 body_from_feed）：list_body 留空，交详情页抓取原文正文"""
    cfg = dict(load_selector_config('INT-14'))
    cfg.pop('body_from_feed', None)
    conn = RssConnector(cfg)
    item = RssConnector._parse_items(load_fixture('INT-14_feed.xml'))[0]
    ref = conn._to_ref(item, cfg['feed_url'])
    assert ref is not None and ref.list_body is None


def test_atom_feed_parses_with_namespace():
    """Atom：默认命名空间、alternate 链接优先、published 日期、content 正文"""
    atom = '''<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom">
  <title>Test Feed</title>
  <entry>
    <title>储能市场 2026 年展望</title>
    <link rel="self" href="https://example.com/feed"/>
    <link rel="alternate" href="https://example.com/a/1"/>
    <published>2026-12-01T08:00:00Z</published>
    <content type="html">&lt;p&gt;第一段&lt;/p&gt;&lt;p&gt;第二段&lt;/p&gt;</content>
  </entry>
</feed>'''
    items = RssConnector._parse_items(atom.encode('utf-8'))
    assert len(items) == 1
    item = items[0]
    assert item['title'] == '储能市场 2026 年展望'
    assert item['link'] == 'https://example.com/a/1', 'Atom 应优先 alternate 链接而非 self'
    assert item['date'] is not None and item['date'].year == 2026
    assert '第一段' in item['body'] and '第二段' in item['body']


def test_content_encoded_preferred_over_description():
    """content:encoded（命名空间）全文优先于 description 摘要"""
    rss = '''<rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/">
<channel>
  <item>
    <title>标题A</title>
    <link>https://example.com/b/1</link>
    <description>仅摘要文本</description>
    <content:encoded><![CDATA[<p>全文第一段</p><p>全文第二段</p>]]></content:encoded>
    <pubDate>Mon, 01 Dec 2026 08:00:00 GMT</pubDate>
  </item>
</channel>
</rss>'''
    item = RssConnector._parse_items(rss)[0]
    assert '全文第一段' in item['body'] and '全文第二段' in item['body']
    assert '仅摘要文本' not in item['body'], '应优先取 content:encoded 全文而非 description'
    assert item['date'] is not None and item['date'].year == 2026


def test_rejects_dtd_and_entity():
    """含 DTD/ENTITY 声明的不可信 XML 直接拒绝解析（安全考量）"""
    evil = '<!DOCTYPE rss [<!ENTITY x "boom">]><rss><channel><item><title>t</title></item></channel></rss>'
    with pytest.raises(ValueError):
        RssConnector._parse_items(evil)
