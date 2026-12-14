"""页内 / 批内去重（排期 #21）：同一批采集中重复条目按 URL 去重，保留首条。

Java 侧仍以 original_url 兜底去重；本模块在 Python 侧**前置去重**，减少重复抓取与推送噪声，
覆盖「响应式双份渲染（同文章两份 DOM）」「列表重复链接」「多入口聚同一文章」等页内重复场景。

不引入跨批次状态（跨批次去重仍由 Java 落库端负责），仅对本次运行结果去重，纯函数、可测。
"""
import logging

log = logging.getLogger(__name__)


def dedup_refs(refs, key=lambda r: getattr(r, 'detail_url', None)):
    """ItemRef 列表按 detail_url 去重（保留首条）；返回 (去重后列表, 剔除数)。"""
    return _dedup(refs, key)


def dedup_items(items, key=lambda d: d.get('original_url')):
    """推送 item 字典列表按 original_url 去重（保留首条）；返回 (去重后列表, 剔除数)。"""
    return _dedup(items, key)


def _dedup(seq, key):
    """按 key 去重（保留首条）；key 为空（URL 缺失）的条目原样保留，不误删。"""
    seen: set = set()
    out = []
    for obj in seq:
        k = key(obj)
        if k:
            if k in seen:
                continue
            seen.add(k)
        out.append(obj)
    return out, len(seq) - len(out)
