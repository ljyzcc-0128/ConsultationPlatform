"""排期 #21 单元测试：页内 / 批内去重（保留首条、空 key 不误删）。"""
from types import SimpleNamespace

from core.dedup import dedup_items, dedup_refs


def test_dedup_refs_keeps_first():
    refs = [
        SimpleNamespace(detail_url='https://x/1'),
        SimpleNamespace(detail_url='https://x/2'),
        SimpleNamespace(detail_url='https://x/1'),   # 重复
    ]
    out, removed = dedup_refs(refs)
    assert [r.detail_url for r in out] == ['https://x/1', 'https://x/2']
    assert removed == 1


def test_dedup_items_keeps_first():
    items = [
        {'original_url': 'https://x/a', 'title': 'A'},
        {'original_url': 'https://x/b', 'title': 'B'},
        {'original_url': 'https://x/a', 'title': 'A2'},   # 重复，应剔除
    ]
    out, removed = dedup_items(items)
    assert [d['title'] for d in out] == ['A', 'B']
    assert removed == 1


def test_dedup_keeps_empty_key():
    """缺 URL（key 为空）的条目原样保留，避免误删"""
    items = [{'original_url': None}, {'original_url': None}, {'original_url': 'https://x/a'}]
    out, removed = dedup_items(items)
    assert len(out) == 3 and removed == 0


def test_dedup_no_duplicates():
    refs = [SimpleNamespace(detail_url='https://x/1'), SimpleNamespace(detail_url='https://x/2')]
    out, removed = dedup_refs(refs)
    assert len(out) == 2 and removed == 0
