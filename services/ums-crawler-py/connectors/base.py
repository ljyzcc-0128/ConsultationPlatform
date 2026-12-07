"""连接器抽象基类与数据结构（依据《信源连接器开发与长期维护手册_Python版_v1.0》4.1节）"""
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from datetime import datetime


@dataclass
class ItemRef:
    """列表页解析出的待抓取条目引用"""
    source_code: str
    detail_url: str
    list_title: str | None = None
    list_publish_time: datetime | None = None
    # 内联条目（inline_items 模式）：列表卡片自带摘要正文、无独立详情页
    # （如 INT-03 eszoneo 未登录仅摘要），fetch_detail 直接复用不再发请求
    list_body: str | None = None


@dataclass
class RawItemDraft:
    """详情页解析出的标准化原始条目，对应 raw.item.fetched 消息中的 item。

    tables/attachments 为 §8.3.2 契约扩展的结构化独立字段（不再仅并入 body）：
    tables 形如 [{"headers": [...], "rows": [[...]]}]；attachments 形如
    [{"name": ..., "url": ..., "ext": ..., "text": ...}]。
    """
    source_code: str
    title: str
    body: str | None
    author: str | None
    publish_time: datetime | None
    original_url: str
    language: str
    task_id: str | None = None
    tables: list = field(default_factory=list)
    attachments: list = field(default_factory=list)
    extra: dict = field(default_factory=dict)


class Connector(ABC):
    """统一连接器接口（对应需求 SRC-003 / ADR-07）"""

    @abstractmethod
    async def fetch_list(self, config: dict, since: datetime | None = None,
                         until: datetime | None = None) -> list[ItemRef]:
        """返回待抓取的条目引用列表"""

    @abstractmethod
    async def fetch_detail(self, ref: ItemRef) -> RawItemDraft:
        """抓取并解析单条详情，返回标准化草稿"""
