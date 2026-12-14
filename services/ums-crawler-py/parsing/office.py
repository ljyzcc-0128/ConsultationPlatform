"""办公文档 / 版式文件附件正文抽取（排期 #20：.ofd / .xlsx / .doc）。

统一入口 `extract_office_text(data, name)`，把「已下载的字节」纯解析为文本（不发网络请求）：
- .xlsx/.xlsm → openpyxl 只读逐表逐行（data_only 取值）
- .docx       → python-docx 段落 + 表格
- .ofd        → 国标版式文件（GB/T 33190，ZIP+XML），收集 TextCode 文本
- .doc        → 旧版二进制：实为 ZIP(docx) / RTF / OLE 三种形态分别尽力抽取

解析失败或结果质量过低一律返回 None，由调用方跳过（不中断采集、不污染正文）。
"""
import io
import logging
import re
import zipfile
from xml.etree import ElementTree as ET

log = logging.getLogger(__name__)

_XLSX_EXTS = ('.xlsx', '.xlsm', '.xltx', '.xltm')
_SHEET_MAX_ROWS = 5000      # 单工作表最大行，防超大附件拖垮内存与正文
_MIN_TEXT_LEN = 8           # 低于该长度视为无有效文本


def _local(tag: str) -> str:
    """去除 XML 命名空间，取局部标签名（OFD 命名空间版本较多）。"""
    return tag.rsplit('}', 1)[-1]


def _ok(text: str | None) -> str | None:
    text = (text or '').strip()
    return text if len(text) >= _MIN_TEXT_LEN else None


def extract_office_text(data: bytes, name: str) -> str | None:
    """按扩展名路由解析；未知类型或解析失败返回 None。"""
    ext = ('.' + name.rsplit('.', 1)[-1].lower()) if '.' in name else ''
    if ext in _XLSX_EXTS:
        return _xlsx_text(data)
    if ext == '.docx':
        return _docx_text(data)
    if ext == '.ofd':
        return _ofd_text(data)
    if ext == '.doc':
        return _doc_text(data)
    return None


# ---------- 表格 .xlsx ----------
def _xlsx_text(data: bytes) -> str | None:
    try:
        from openpyxl import load_workbook
    except ImportError:  # 依赖缺失时安全跳过
        log.warning('[office] 未安装 openpyxl，跳过 .xlsx 解析')
        return None
    try:
        wb = load_workbook(io.BytesIO(data), read_only=True, data_only=True)
    except Exception as exc:
        log.debug('[office] .xlsx 打开失败: %s', exc)
        return None
    parts: list[str] = []
    try:
        for ws in wb.worksheets:
            lines: list[str] = []
            for i, row in enumerate(ws.iter_rows(values_only=True)):
                if i >= _SHEET_MAX_ROWS:
                    lines.append('...（超出行数上限，已截断）')
                    break
                cells = [('' if c is None else str(c)).strip() for c in row]
                if any(cells):
                    lines.append(' | '.join(cells).rstrip(' |'))
            if lines:
                parts.append(f'[工作表: {ws.title}]\n' + '\n'.join(lines))
    finally:
        wb.close()
    return _ok('\n\n'.join(parts))


# ---------- Word .docx ----------
def _docx_text(data: bytes) -> str | None:
    try:
        from docx import Document
    except ImportError:
        log.warning('[office] 未安装 python-docx，跳过 .docx 解析')
        return None
    try:
        doc = Document(io.BytesIO(data))
    except Exception as exc:
        log.debug('[office] .docx 打开失败: %s', exc)
        return None
    parts: list[str] = []
    for p in doc.paragraphs:               # 正文段落
        t = (p.text or '').strip()
        if t:
            parts.append(t)
    for tbl in doc.tables:                 # 文档内表格
        for row in tbl.rows:
            cells = [c.text.strip() for c in row.cells]
            if any(cells):
                parts.append(' | '.join(cells).rstrip(' |'))
    return _ok('\n'.join(parts))


# ---------- 版式文件 .ofd ----------
def _ofd_text(data: bytes) -> str | None:
    """OFD 为 ZIP 包，文本在各页 Content.xml 的 TextCode 元素内。"""
    try:
        zf = zipfile.ZipFile(io.BytesIO(data))
    except Exception as exc:
        log.debug('[office] .ofd 打开失败: %s', exc)
        return None
    parts: list[str] = []
    with zf:
        for zip_name in zf.namelist():
            if not zip_name.lower().endswith('.xml'):
                continue
            try:
                root = ET.fromstring(zf.read(zip_name))
            except Exception:
                continue
            texts = [(e.text or '').strip() for e in root.iter()
                     if _local(e.tag) == 'TextCode']
            texts = [t for t in texts if t]
            if texts:
                parts.append('\n'.join(texts))
    return _ok('\n'.join(parts))


# ---------- 旧版 Word .doc ----------
def _doc_text(data: bytes) -> str | None:
    """旧版 .doc 三种形态：① 实为 ZIP(docx) ② RTF 正文 ③ OLE 二进制尽力抽取。"""
    if data[:4] == b'PK\x03\x04':
        return _docx_text(data)
    if data[:5] == b'{\\rtf':
        return _rtf_text(data)
    return _ole_doc_text(data)


_RTF_UNICODE_RE = re.compile(r'\\u(-?\d+)\s?')


def _rtf_text(data: bytes) -> str | None:
    """RTF：处理 \\uN Unicode 转义并剥离控制字（best-effort）。"""
    txt = data.decode('latin-1', errors='replace')
    txt = _RTF_UNICODE_RE.sub(lambda m: chr(int(m.group(1)) & 0xFFFF), txt)
    txt = re.sub(r"\\'[0-9a-fA-F]{2}", '', txt)        # 十六进制字符转义
    txt = re.sub(r'\\[a-zA-Z]+-?\d* ?', '', txt)        # 控制字
    txt = txt.replace('\\{', '{').replace('\\}', '}').replace('\\\\', '\\')
    txt = re.sub(r'[{}]', '', txt)
    txt = re.sub(r'[ \t]{2,}', ' ', txt)
    return _ok('\n'.join(l.strip() for l in txt.splitlines() if l.strip()))


def _ole_doc_text(data: bytes) -> str | None:
    """OLE 二进制 .doc：按 FIB 的 fcMin/fcMac 取主文本区，尽力解码并做质量门禁。"""
    try:
        import olefile
    except ImportError:
        log.warning('[office] 未安装 olefile，跳过旧版 .doc 解析')
        return None
    try:
        ole = olefile.OleFileIO(io.BytesIO(data))
    except Exception as exc:
        log.debug('[office] .doc(OLE) 打开失败: %s', exc)
        return None
    try:
        if not ole.exists('WordDocument'):
            return None
        raw = ole.openstream('WordDocument').read()
    finally:
        ole.close()
    if len(raw) < 0x20:
        return None
    fc_min = int.from_bytes(raw[0x18:0x1C], 'little')   # FIB: 主文本起始
    fc_mac = int.from_bytes(raw[0x1C:0x20], 'little')   # FIB: 主文本结束
    if not (0 <= fc_min < fc_mac <= len(raw)):
        return None
    chunk = raw[fc_min:fc_mac]
    text = _decode_doc_chunk(chunk)
    return _ok(text) if _text_quality_ok(text) else None


def _decode_doc_chunk(chunk: bytes) -> str:
    """Word 主文本区多为压缩 Unicode（UTF-16LE）或站点代码页（中文=CP936）。"""
    zeros = chunk[:2000].count(0)
    if zeros > len(chunk[:2000]) * 0.3:                 # 大量 0x00 → UTF-16LE
        text = chunk.decode('utf-16-le', errors='replace')
    else:
        for enc in ('gbk', 'utf-8', 'latin-1'):
            try:
                text = chunk.decode(enc)
                break
            except UnicodeDecodeError:
                continue
        else:                                            # pragma: no cover
            text = chunk.decode('latin-1', errors='replace')
    text = re.sub(r'[\x00-\x08\x0b\x0c\x0e-\x1f]', '', text)   # 去控制符
    text = re.sub(r'[\r\x07\x0d]', '\n', text)
    return '\n'.join(l.strip() for l in text.splitlines() if len(l.strip()) >= 2)


def _text_quality_ok(text: str) -> bool:
    """质量门禁：可读字符占比达标才采用，避免二进制噪声污染正文。"""
    if not text:
        return False
    meaningful = sum(1 for c in text if c.isalnum() or '\u4e00' <= c <= '\u9fff')
    return meaningful / len(text) >= 0.5
