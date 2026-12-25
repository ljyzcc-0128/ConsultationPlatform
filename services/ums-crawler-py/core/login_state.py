"""信源登录态登记表与可用性检查（排期 #19：登录态管理）。

统一登记各信源的**认证方式、相关环境变量名与登录态文件位置**，并提供**只读**可用性检查：
- 只报告「是否已配置 / 登录态文件是否存在」等布尔事实，**绝不输出任何凭据内容或密文**；
- 与 core/alert.py 的告警通道、supplychain/service.py 的主动巡检互补，
  为本模块提供「一处可查全部登录态需求」的登记视图；
- 另登记「登录墙 / 订阅墙」受限源（不绕过，见问题清单 §7 合规红线）。

本模块只做登记与只读检查，**不发起登录、不改变抓取行为**。
"""
import logging
import os
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class CredentialSource:
    """一个需登录态的信源/数据源登记项。"""
    code: str                        # 信源标识
    name: str                        # 名称
    auth: str                        # 认证方式（人读）
    alternatives: tuple = ()         # 环境变量组合：每项为「需全部非空」的变量名元组；任一组合即视为已配置
    state_file: tuple | None = None  # (环境变量名, 默认路径)：登录态文件（Playwright storage_state 等）
    note: str = ''                   # 备注（失效处置）


@dataclass(frozen=True)
class RestrictedSource:
    """受限源登记：登录墙 / 订阅墙 / 不对抗，本平台不绕过。"""
    code: str
    name: str
    reason: str
    status: str = '受限'             # 受限 / 待凭据


# 需登录态的信源登记（env 只登记**变量名**，取值永不输出）
CREDENTIAL_SOURCES: tuple[CredentialSource, ...] = (
    CredentialSource(
        code='P-09', name='S&P Global Connect', auth='storage_state 或 账密自动登录（Okta OIE 表单）',
        alternatives=(('UMS_SPG_USERNAME', 'UMS_SPG_PASSWORD'),),
        state_file=('UMS_SPG_STATE', str(Path.home() / '.ums-crawler' / 'spg_state.json')),
        note='Okta 会话级 cookie <1 天失效（storage_state 无法长期复用）；'
             '会话失效自动账密重登并重试，遇推送确认等手机点按；人工兜底跑 scripts/spg_login.py',
    ),
    CredentialSource(
        code='SMM', name='SMM 上海有色网', auth='cookie 或 账号密码（4.0/auth，MD5）',
        alternatives=(('SMM_COOKIE',), ('SMM_USERNAME', 'SMM_PASSWORD')),
        note='token 每次刷新轮换，现取现用；10060=登录过期 / 10066=设备超限',
    ),
    CredentialSource(
        code='SCI99', name='卓创资讯', auth='cookie 或 账号密码（Playwright 自动登录）',
        alternatives=(('SCI99_COOKIE',), ('SCI99_USERNAME', 'SCI99_PASSWORD')),
        state_file=('SCI99_STORAGE_FILE', str(Path.home() / '.ums-crawler' / 'sci99_storage.json')),
        note='cookie 注入优先；否则自动登录并持久化登录态文件复用',
    ),
)

# 受限源登记（登录墙/订阅墙/不对抗：不绕过，见问题清单 §7）
RESTRICTED_SOURCES: tuple[RestrictedSource, ...] = (
    RestrictedSource('INT-03', 'eszoneo', '需账号；未登录仅摘要级条目（inline_items），全文不绕登录'),
    RestrictedSource('P-07', 'BloombergNEF', '订阅墙：公开列表无日期/正文，不绕过'),
    RestrictedSource('P-10', 'Wood Mackenzie', '登录/订阅墙 + JS 列表，不绕过'),
    RestrictedSource('P-15', 'InfoLink', '销售/订阅制产品目录，无公开日期/正文'),
)


def _env_set(name: str) -> bool:
    """环境变量是否已配置（非空，且不读取具体值）。"""
    return bool(os.environ.get(name, '').strip())


def _any_alternatives_set(alternatives: tuple) -> bool:
    """任一环境变量组合全部非空 → 已配置。"""
    for group in alternatives:
        if group and all(_env_set(name) for name in group):
            return True
    return False


def _resolve_state_path(state_file: tuple | None) -> Path | None:
    """解析登录态文件路径：环境变量优先，缺省用登记默认路径。"""
    if not state_file:
        return None
    env_name, default = state_file
    value = os.environ.get(env_name, '').strip() or default
    return Path(value)


def check_credentials() -> dict:
    """只读巡检：逐源返回「是否已配置 / 登录态文件是否存在 / 是否可用」。

    仅输出布尔与变量名，**不含任何凭据值**；不发起网络请求、不触发登录。
    """
    items: list[dict] = []
    available_count = 0
    for src in CREDENTIAL_SOURCES:
        configured = _any_alternatives_set(src.alternatives)
        state_path = _resolve_state_path(src.state_file)
        state_present = bool(state_path and state_path.exists()) if state_path else None
        available = configured or bool(state_present)
        if available:
            available_count += 1
        item = {
            'code': src.code,
            'name': src.name,
            'auth': src.auth,
            'env_names': [name for group in src.alternatives for name in group],
            'configured': configured,
            'state_file_env': src.state_file[0] if src.state_file else None,
            'state_present': state_present,
            'available': available,
            'note': src.note,
        }
        items.append(item)
    checked_at = datetime.now(timezone.utc).isoformat().replace('+00:00', 'Z')
    return {
        'checked_at': checked_at,
        'items': items,
        'summary': {'available': available_count, 'total': len(items)},
    }


def restricted_sources() -> list[dict]:
    """受限源登记（登录墙/订阅墙/不对抗，不绕过）。"""
    return [
        {'code': s.code, 'name': s.name, 'status': s.status, 'reason': s.reason}
        for s in RESTRICTED_SOURCES
    ]
