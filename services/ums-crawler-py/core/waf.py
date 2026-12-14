"""WAF 分级对抗策略与选择器目录审计（排期 #19：TLS 指纹 / Cloudflare / Azure）。

设计原则（问题清单 §5「WAF 分级响应」/ §7「合规红线」）：
- 分级而非一套方案硬扛：按站点 WAF 类型选择最小对抗的合规手段；
- 不绕过验证码 / 登录墙 / 订阅墙；政府与监管站不对抗，走官方渠道；
- 分级由信源配置**声明式推导**（js_render / fetch_transport / verify_ssl / entry_url），
  无法从配置推导的政策性拦截在此登记（POLICY_OVERRIDES），审计结果可视、可复核。

本模块只做「策略推导 + 目录审计」，**不改变任何连接器的抓取行为**。
"""
import logging
from dataclasses import dataclass
from pathlib import Path

import yaml

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class Tier:
    """一个 WAF 对抗分级：处置手段与合规定位。"""
    code: str
    name: str
    strategy: str   # 具体处置手段（人读）
    mode: str       # 机器可读的处置类别：direct/transport/render/archive/refuse


# T0~T4 分级目录（问题清单 §5）
TIERS: dict[str, Tier] = {
    'T0': Tier('T0', '直连无障碍', 'httpx 直连；无 WAF 拦截', 'direct'),
    'T1': Tier('T1', 'TLS 指纹绕行',
               'WAF 按 TLS 指纹拦截 httpx：改系统 curl（fetch_transport: curl）或放宽证书校验'
               '（verify_ssl: false），非对抗性（未过验证码/挑战，仅换合规客户端）', 'transport'),
    'T2': Tier('T2', 'JS 渲染挑战',
               'Cloudflare / Azure WAF 挑战或 SPA：Playwright 真浏览器渲染（js_render: true）', 'render'),
    'T3': Tier('T3', '归档镜像',
               '直连与渲染均被拦：走 Wayback Machine 公开快照（entry_url 含 web.archive.org）', 'archive'),
    'T4': Tier('T4', '不对抗·官方渠道',
               '政府/监管站 WAF 或登录/订阅墙：不绕过，须 IP 白名单 / 官方接口 / 账号订阅条件成熟',
               'refuse'),
}

# 政策覆盖：无法从配置键推导的「不对抗」拦截（问题清单 §5/§7）
# key=source_code，value=不对抗原因（人读，进审计依据）
POLICY_OVERRIDES: dict[str, str] = {
    'INT-05': '政府监管站（FERC）WAF 403：不对抗，走 IP 白名单/官方数据接口',
    'M-07': '订阅栏目 Cloudflare 挑战（Just a moment）+ 付费墙：不绕过，待账号/IP 白名单',
}


def _norm_source_code(config: dict) -> str:
    return str(config.get('source_code') or '').strip().upper()


def classify(config: dict) -> dict:
    """按信源配置推导 WAF 分级，返回分级详情（含判定依据 signals）。

    优先级（先命中先定级）：
    - 显式 waf_tier 覆盖 > no_bypass→T4 > 政策覆盖(POLICY_OVERRIDES)→T4
    - > entry_url 含 web.archive.org→T3 > fetch_transport==curl 或 verify_ssl is False→T1
    - > js_render→T2 > 默认 T0。
    """
    explicit = str(config.get('waf_tier') or '').strip().upper()
    if explicit in TIERS:
        signals = [f'waf_tier={explicit}（配置显式声明）']
    elif config.get('no_bypass'):
        explicit = 'T4'
        signals = ['no_bypass=true（配置显式拒绝对抗）']
    elif _norm_source_code(config) in POLICY_OVERRIDES:
        explicit = 'T4'
        code = _norm_source_code(config)
        signals = [f'政策覆盖：{POLICY_OVERRIDES[code]}']
    elif 'web.archive.org' in str(config.get('entry_url') or ''):
        explicit = 'T3'
        signals = ['entry_url 含 web.archive.org（Wayback 归档镜像）']
    elif config.get('fetch_transport') == 'curl':
        explicit = 'T1'
        signals = ['fetch_transport=curl（系统 curl 绕 TLS 指纹）']
    elif config.get('verify_ssl') is False:
        explicit = 'T1'
        signals = ['verify_ssl=false（放宽证书校验，仅信任链问题）']
    elif config.get('js_render'):
        explicit = 'T2'
        signals = ['js_render=true（Playwright 真浏览器渲染）']
    else:
        explicit = 'T0'
        signals = ['无 WAF 相关配置']

    tier = TIERS[explicit]
    return {
        'tier': tier.code,
        'tier_name': tier.name,
        'strategy': tier.strategy,
        'mode': tier.mode,
        'signals': signals,
    }


def tier_of(config: dict) -> str:
    """便捷方法：仅返回分级代码（T0~T4）。"""
    return classify(config)['tier']


def _raw_signals(config: dict) -> dict:
    """原始配置信号（用于一致性核查）。"""
    return {
        'curl': config.get('fetch_transport') == 'curl',
        'noverify': config.get('verify_ssl') is False,
        'render': bool(config.get('js_render')),
        'archive': 'web.archive.org' in str(config.get('entry_url') or ''),
        'nobypass': bool(config.get('no_bypass')),
    }


def _consistency_issues(tier_code: str, raw: dict) -> list[str]:
    """一致性核查：分级与配置手段互为矛盾时给出问题清单（供人工复核）。"""
    issues: list[str] = []
    if tier_code == 'T4' and any(raw[k] for k in ('curl', 'noverify', 'render', 'archive')):
        issues.append('声明 T4 不对抗，却配置了绕行手段（curl/verify_ssl/js_render/archive）')
    if raw['curl'] and raw['render']:
        issues.append('fetch_transport=curl 与 js_render 互斥（curl 优先会跳过渲染）')
    if raw['archive'] and (raw['curl'] or raw['render']):
        issues.append('归档镜像为静态 HTML，不应再叠加 curl/js_render')
    return issues


def audit(selectors_dir) -> dict:
    """遍历选择器目录，逐源输出 WAF 分级、处置策略、判定依据与一致性核查。

    只读审计：不发起任何网络请求，不改变抓取行为。用于运维/合规核对当前分级是否恰当。
    """
    base = Path(selectors_dir)
    sources: list[dict] = []
    summary: dict[str, int] = {code: 0 for code in TIERS}
    inconsistent = 0

    for path in sorted(base.glob('*.yaml')):
        try:
            with open(path, encoding='utf-8') as f:
                cfg = yaml.safe_load(f) or {}
        except Exception as exc:  # 单文件解析失败不影响整体审计
            log.warning('[waf] 审计时解析失败 %s: %s', path.name, exc)
            sources.append({'source_code': path.stem.upper(), 'file': path.name,
                            'error': str(exc)[:200]})
            continue
        if not isinstance(cfg, dict):
            cfg = {}
        cfg.setdefault('source_code', path.stem.upper())
        info = classify(cfg)
        raw = _raw_signals(cfg)
        issues = _consistency_issues(info['tier'], raw)
        summary[info['tier']] = summary.get(info['tier'], 0) + 1
        if issues:
            inconsistent += 1
        sources.append({
            'source_code': _norm_source_code(cfg),
            'source_name': cfg.get('source_name') or '',
            'file': path.name,
            'tier': info['tier'],
            'tier_name': info['tier_name'],
            'strategy': info['strategy'],
            'mode': info['mode'],
            'signals': info['signals'],
            'inconsistent': bool(issues),
            'issues': issues,
        })

    return {
        'selectors_dir': str(base),
        'catalog': {code: {'name': t.name, 'strategy': t.strategy, 'mode': t.mode}
                    for code, t in TIERS.items()},
        'sources': sources,
        'summary': summary,
        'inconsistent_count': inconsistent,
    }
