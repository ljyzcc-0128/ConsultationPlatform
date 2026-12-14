"""排期 #20 单元测试：表格 / 二进制附件正文抽取（.xlsx / .docx / .ofd / .doc）。

全部用内存构造的样本（openpyxl / python-docx / 手写最小 ZIP），不发网络请求。
"""
import asyncio
import io
import zipfile

from connectors.web_page import WebPageConnector
from parsing import office


# ---------- 内存样本构造 ----------

def _build_xlsx() -> bytes:
    """openpyxl 写一张含中文的工作表"""
    from openpyxl import Workbook
    wb = Workbook()
    ws = wb.active
    ws.title = '装机数据'
    ws.append(['省份', '储能装机(MWh)'])
    ws.append(['广东', 1200])
    bio = io.BytesIO()
    wb.save(bio)
    return bio.getvalue()


def _build_docx() -> bytes:
    """python-docx 写段落 + 表格"""
    from docx import Document
    doc = Document()
    doc.add_paragraph('虚拟电厂储能配置比例不低于15%')
    tbl = doc.add_table(rows=2, cols=2)
    tbl.cell(0, 0).text = '省份'
    tbl.cell(0, 1).text = '容量'
    tbl.cell(1, 0).text = '江苏'
    tbl.cell(1, 1).text = '800'
    bio = io.BytesIO()
    doc.save(bio)
    return bio.getvalue()


def _build_ofd(text: str) -> bytes:
    """手写最小 OFD（ZIP+XML）：Content.xml 内 TextCode 文本"""
    xml = (
        '<?xml version="1.0" encoding="UTF-8"?>'
        '<ofd:Page xmlns:ofd="http://www.ofdspec.org/2016">'
        '<ofd:Content><ofd:TextObject>'
        f'<ofd:TextCode>{text}</ofd:TextCode>'
        '</ofd:TextObject></ofd:Content></ofd:Page>'
    )
    bio = io.BytesIO()
    with zipfile.ZipFile(bio, 'w') as zf:
        zf.writestr('OFD.xml', '<ofd:OFD xmlns:ofd="http://www.ofdspec.org/2016"/>')
        zf.writestr('Doc_0/Pages/Page_0/Content.xml', xml.encode('utf-8'))
    return bio.getvalue()


def _build_rtf(text: str) -> bytes:
    """构造含 \\uN Unicode 转义的最小 RTF（中文按 \\uNNNN 表示）"""
    body = ''.join(f'\\u{ord(c)}' if ord(c) > 127 else c for c in text)
    return ('{\\rtf1\\ansi\\deff0 ' + body + '}').encode('latin-1')


# ---------- 分派与各类型解析 ----------

def test_xlsx_text_extracted():
    text = office.extract_office_text(_build_xlsx(), '装机清单.xlsx')
    assert text and '工作表' in text
    assert '广东' in text and '1200' in text


def test_docx_text_with_table():
    text = office.extract_office_text(_build_docx(), '通知.docx')
    assert text and '虚拟电厂' in text
    assert '江苏' in text and '800' in text, 'docx 表格未抽取'


def test_ofd_text_extracted():
    text = office.extract_office_text(_build_ofd('虚拟电厂储能配置比例不低于15%'), '规划.ofd')
    assert text and '虚拟电厂' in text and '15%' in text


def test_doc_renamed_docx():
    """实为 docx 的 .doc（PK 魔数）按 docx 抽取"""
    text = office.extract_office_text(_build_docx(), '旧版通知.doc')
    assert text and '虚拟电厂' in text


def test_doc_rtf_text():
    text = office.extract_office_text(_build_rtf('BESS 虚拟电厂储能报告2026'), '报告.doc')
    assert text and '虚拟电厂' in text and 'BESS' in text


def test_doc_bogus_bytes_returns_none():
    assert office.extract_office_text(b'not a real office file at all', 'broken.doc') is None


def test_ofd_bogus_bytes_returns_none():
    assert office.extract_office_text(b'not a zip file', 'broken.ofd') is None


def test_xlsx_bogus_bytes_returns_none():
    assert office.extract_office_text(b'not a xlsx', 'broken.xlsx') is None


def test_unknown_extension_returns_none():
    assert office.extract_office_text(b'anything', 'a.pptx') is None


# ---------- 与 WebPageConnector 接线（附件跟采） ----------

def test_collect_attachments_parses_ofd(monkeypatch):
    """详情页 .ofd 附件：_collect_attachments 下载后经 parsing.office 抽成正文"""
    conn = WebPageConnector({'source_code': 'CN-12', 'follow_attachments': True,
                             'attachment_extensions': ['.ofd']})
    ofd = _build_ofd('虚拟电厂储能配置比例不低于15%')

    async def fake_get_raw(client, url):
        return ofd

    monkeypatch.setattr(conn, '_get_raw', fake_get_raw)
    html = '<a href="/docs/plan.ofd">附件下载</a>'
    atts = asyncio.run(conn._collect_attachments(None, html, 'https://www.ndrc.gov.cn/zcfb/'))
    assert len(atts) == 1
    assert atts[0]['ext'] == 'ofd' and atts[0]['name'] == 'plan.ofd'
    assert '虚拟电厂' in atts[0]['text']


def test_collect_attachments_skips_unparsable(monkeypatch):
    """附件解析失败（非 office 二进制）跳过，不产出条目也不抛异常"""
    conn = WebPageConnector({'source_code': 'CN-12', 'follow_attachments': True,
                             'attachment_extensions': ['.ofd']})

    async def fake_get_raw(client, url):
        return b'garbage binary content that is not a zip'

    monkeypatch.setattr(conn, '_get_raw', fake_get_raw)
    html = '<a href="/docs/bad.ofd">附件</a>'
    atts = asyncio.run(conn._collect_attachments(None, html, 'https://www.ndrc.gov.cn/zcfb/'))
    assert atts == []
