"""供应链采集编排：广期所/SMM/卓创 采集 → HTTP 直推 Java。

只采集与推送，不落库（数据加工在 Java /internal/ingest：校验→upsert→异动事件→采集日志）。
"""
import json
import logging
import os
import time
import uuid
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import httpx

from core.alert import alert_credential, credential_warn_hours
from ingest_client import push_ingest
from settings import (GFEX_BACKFILL_DAYS, GFEX_BASE_URL, GFEX_VARIETIES,
                      SCI99_BASE_URL, SCI99_COOKIE, SCI99_MORNING_URL,
                      SCI99_PASSWORD, SCI99_STORAGE_FILE, SCI99_USERNAME,
                      SMM_COOKIE, SMM_PASSWORD, SMM_USERNAME)
from supplychain.gfex import fetch_wbill
from supplychain.message import build_message, build_quote_message
from supplychain.sci99 import (Sci99Error, _auth_token_expiry, _fmt_ts,
                               fetch_n2_morning, login_cookie)
from supplychain.smm import SmmLoginError, build_session, fetch_metric, METRICS

log = logging.getLogger(__name__)

# S&P Global Connect 会话文件（与 connectors/spg_connect.py 保持一致）
_SPG_STATE_DEFAULT = str(Path.home() / '.ums-crawler' / 'spg_state.json')

SOURCE_NAME_SMM = 'SMM上海有色网'
SOURCE_NAME_SCI99 = '卓创资讯'


def parse_trade_date(value: str | None) -> date:
    """交易日解析：支持 yyyy-MM-dd 与 yyyyMMdd；缺省=今天（北京时间口径）"""
    if not value:
        return datetime.now(timezone.utc).astimezone(
            timezone(timedelta(hours=8))).date()
    for fmt in ('%Y-%m-%d', '%Y%m%d'):
        try:
            return datetime.strptime(value, fmt).date()
        except ValueError:
            continue
    raise ValueError(f'交易日格式不合法: {value}（支持 yyyy-MM-dd / yyyyMMdd）')


def _iso(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).isoformat().replace('+00:00', 'Z')


async def run_gfex_collection(trade_date: date | None = None,
                              varieties: list[str] | None = None,
                              trigger_type: str = 'MANUAL') -> dict:
    """执行一次广期所仓单采集：从目标日向前回填 GFEX_BACKFILL_DAYS 自然日内
    全部交易日数据（非交易日接口无数据自动跳过），供前端日期-数量曲线展示。

    返回 {task_id, fetched, published, failed, errors, ...}（HTTP 触发响应口径）。
    """
    task_id = uuid.uuid4().hex
    started = datetime.now(timezone.utc)
    wanted = [v.strip().lower() for v in (varieties or GFEX_VARIETIES) if v.strip()]
    target = trade_date or parse_trade_date(None)

    entries, errors = [], []
    async with httpx.AsyncClient(timeout=20) as client:
        for variety in wanted:
            got_any = False
            for offset in range(GFEX_BACKFILL_DAYS):
                probe = target - timedelta(days=offset)
                try:
                    entry = await fetch_wbill(client, GFEX_BASE_URL, variety, probe)
                except Exception as exc:
                    errors.append({'variety': variety, 'trade_date': probe.isoformat(),
                                   'error': str(exc)[:300]})
                    log.warning('[gfex-%s] %s 抓取失败: %s', variety, probe, exc)
                    break  # 请求层异常不回溯（接口/网络故障，重试无意义）
                if entry is not None:
                    got_any = True
                    entries.append(entry)
                # entry is None → 非交易日/数据未生成，继续向前探
            else:
                if not got_any:
                    errors.append({'variety': variety, 'trade_date': target.isoformat(),
                                   'error': f'回填窗口 {GFEX_BACKFILL_DAYS} 天内无数据'})
                continue
            # break 只来自上方异常分支（已记录 error），此处不再重复计数
    # 按日期升序整理（同品种），消费端按 (品种,日期) 幂等，顺序仅影响日志可读性
    entries.sort(key=lambda e: (e.variety, e.trade_date))

    finished = datetime.now(timezone.utc)
    message = build_message(task_id, entries, errors, trigger_type,
                            _iso(started), _iso(finished))
    published = await _push(message, task_id, '仓单')

    summary = {
        'task_id': task_id,
        'source_code': 'supplychain/gfex',
        'source_name': '广期所',
        'trigger_type': trigger_type,
        'started_at': _iso(started),
        'finished_at': _iso(finished),
        'trade_date': target.isoformat(),
        'fetched': len(entries),
        'published': published,
        'failed': len(errors),
        'errors': errors[:20],
        'mode': 'http',
    }
    log.info('[gfex] 采集完成: %s', {k: summary[k] for k in
                                    ('task_id', 'fetched', 'failed', 'published', 'mode')})
    return summary


async def run_smm_collection(trade_date: date | None = None,
                             metrics: list[str] | None = None,
                             period: str | None = None,
                             trigger_type: str = 'MANUAL') -> dict:
    """执行一次 SMM 采集：登录态构建（cookie 注入优先）→ 逐指标拉取时间序列 → 推送 Java。

    取数走数据中台 user_data_complex_proto，单指标一次请求即取回回看窗口内全部数据点
    （日报/周报/月报按原生周期返回；钢材等仅日度的指标在采集侧聚合为周/月均价）。
    period（daily/weekly/monthly）按指标官网更新周期过滤，配合调度侧拆分的
    日/周/月任务实现「跟随官网更新频率」；缺省采集全部指标。
    登录失败/设备超限（10066）不 crash：task 摘要标记 failed 并写明原因，同时推送空
    entries 消息（Java 侧落 FAILED 采集任务日志，与 gfex「全失败也推送」口径一致）。
    返回 {task_id, fetched, published, failed, errors, ...}（HTTP 触发响应口径）。
    """
    task_id = uuid.uuid4().hex
    started = datetime.now(timezone.utc)
    wanted = [m.strip() for m in (metrics or list(METRICS)) if m.strip() in METRICS]
    if period:
        wanted = [m for m in wanted if METRICS[m].get('period') == period]
    target = trade_date or parse_trade_date(None)

    entries, errors = [], []
    async with httpx.AsyncClient(timeout=30, follow_redirects=True) as client:
        session = await build_session(client, SMM_USERNAME, SMM_PASSWORD, SMM_COOKIE)
        errors.extend({'metric': '', 'error': w} for w in session.warnings)
        if session.warnings:
            alert_credential(
                SOURCE_NAME_SMM, '登录态异常',
                detail='；'.join(str(w) for w in session.warnings)[:300],
                hint='请重新登录 SMM 刷新 Cookie（SMM_COOKIE），或核对 SMM_USERNAME/SMM_PASSWORD')

        for code in wanted:
            metric = METRICS[code]
            try:
                got = await fetch_metric(client, session, code, metric, target)
            except SmmLoginError as exc:
                # 登录墙/10066 设备超限影响全部指标，直接终止本轮
                errors.append({'metric': code, 'error': str(exc)[:300]})
                log.warning('[smm-%s] 取数终止: %s', code, exc)
                alert_credential(
                    SOURCE_NAME_SMM, '登录失效/设备超限',
                    detail=str(exc)[:300],
                    hint='10060=登录过期 / 10066=设备超限：请重新登录刷新 SMM_COOKIE')
                break
            except Exception as exc:
                errors.append({'metric': code, 'error': str(exc)[:300]})
                log.warning('[smm-%s] 抓取失败: %s', code, exc)
                continue
            if got:
                entries.extend(got)
            else:
                errors.append({'metric': code, 'error': '回看窗口内无数据'})

    finished = datetime.now(timezone.utc)
    message = build_quote_message('smm', 'supplychain.smm.fetched', SOURCE_NAME_SMM, task_id,
                                  entries, errors, trigger_type, _iso(started), _iso(finished))
    published = await _push(message, task_id, 'SMM')

    summary = {
        'task_id': task_id,
        'source_code': 'supplychain/smm',
        'source_name': SOURCE_NAME_SMM,
        'trigger_type': trigger_type,
        'started_at': _iso(started),
        'finished_at': _iso(finished),
        'trade_date': target.isoformat(),
        'fetched': len(entries),
        'published': published,
        'failed': len(errors),
        'errors': errors[:20],
        'mode': 'http',
    }
    log.info('[smm] 采集完成: %s', {k: summary[k] for k in
                                    ('task_id', 'fetched', 'failed', 'published', 'mode')})
    return summary


async def run_sci99_collection(trade_date: date | None = None,
                               trigger_type: str = 'MANUAL') -> dict:
    """执行一次卓创氮气早间提示采集：cookie 注入 → 列表页 → 正文解析华东价格 → HTTP 推送 Java。

    未配置/失效 SCI99_COOKIE 或解析失败均不 crash：task 摘要标记 failed 并写明原因，
    同时推送空 entries 消息保证 Java 侧落 FAILED 采集任务日志。
    """
    task_id = uuid.uuid4().hex
    started = datetime.now(timezone.utc)
    target = trade_date or parse_trade_date(None)

    entries, errors, commentary = [], [], None
    cookie = SCI99_COOKIE
    try:
        if not cookie.strip():
            # cookie 未配置 → 账号密码 Playwright 自动登录（登录态持久化复用）
            cookie = await login_cookie(SCI99_USERNAME, SCI99_PASSWORD)
    except Sci99Error as exc:
        errors.append({'metric': 'sci99-login', 'error': str(exc)[:300]})
        log.warning('[sci99] 自动登录失败: %s', exc)
        alert_credential(
            SOURCE_NAME_SCI99, '登录失效',
            detail=str(exc)[:300],
            hint='请重新登录刷新卓创登录态（SCI99_STORAGE_FILE），或更新 SCI99_COOKIE')
    except Exception as exc:
        errors.append({'metric': 'sci99-login', 'error': str(exc)[:300]})
        log.warning('[sci99] 自动登录异常: %s', exc)

    if not cookie.strip():
        if not errors:
            errors.append({'metric': '', 'error': '未配置 SCI99_COOKIE/SCI99_USERNAME，'
                                                  '无法建立卓创登录态'})
            alert_credential(
                SOURCE_NAME_SCI99, '未配置登录态',
                detail='未配置 SCI99_COOKIE / SCI99_USERNAME',
                hint='请注入 SCI99_COOKIE，或配置账号密码以自动登录')
    else:
        try:
            async with httpx.AsyncClient(timeout=20, follow_redirects=True) as client:
                # 华东区块逐市场一条（subject=市场名），单篇文章产出多条指标点
                # commentary：文章级点评/关键因素/趋势预判（随当日文章一并上送落库）
                market_entries, commentary = await fetch_n2_morning(
                    client, cookie, SCI99_BASE_URL, SCI99_MORNING_URL, target)
                entries.extend(market_entries)
        except Sci99Error as exc:
            errors.append({'metric': 'sci99-n2-eastchina', 'error': str(exc)[:300]})
            log.warning('[sci99] 抓取失败: %s', exc)
            alert_credential(
                SOURCE_NAME_SCI99, '登录态失效或栏目结构变化',
                detail=str(exc)[:300],
                hint='请更新 SCI99_COOKIE 或重新登录刷新登录态；并核对栏目路径 SCI99_MORNING_URL')
        except Exception as exc:
            errors.append({'metric': 'sci99-n2-eastchina', 'error': str(exc)[:300]})
            log.warning('[sci99] 抓取异常: %s', exc)

    finished = datetime.now(timezone.utc)
    message = build_quote_message('sci99', 'supplychain.sci99.fetched', SOURCE_NAME_SCI99, task_id,
                                  entries, errors, trigger_type, _iso(started), _iso(finished),
                                  commentary=commentary)
    published = await _push(message, task_id, '卓创')

    summary = {
        'task_id': task_id,
        'source_code': 'supplychain/sci99',
        'source_name': SOURCE_NAME_SCI99,
        'trigger_type': trigger_type,
        'started_at': _iso(started),
        'finished_at': _iso(finished),
        'trade_date': target.isoformat(),
        'fetched': len(entries),
        'published': published,
        'failed': len(errors),
        'errors': errors[:20],
        'mode': 'http',
    }
    log.info('[sci99] 采集完成: %s', {k: summary[k] for k in
                                      ('task_id', 'fetched', 'failed', 'published', 'mode')})
    return summary


async def _push(message: dict, task_id: str, label: str) -> int:
    """推送任务消息到 Java /internal/ingest（ingest_client 内置 3 次重试）。
    推送失败计入日志并返回 0（本次数据丢失，由下次定时采集回补）。"""
    try:
        await push_ingest(message)
        return 1
    except Exception as exc:
        log.exception('[%s] 采集结果推送 Java 失败 task_id=%s', label, task_id)
        return 0


# ---- 登录态巡检（主动临期预警）----

def _credential_warn_seconds() -> float:
    return credential_warn_hours() * 3600.0


def _check_state_expiry(label: str, path: str, storage_kind: str) -> dict:
    """读取 Playwright storage_state，返回会话到期状态并对临期/过期发起告警。

    storage_kind='sci99'：取 auth 会话 JWT 的 exp；
    storage_kind='spg'：取各 cookie expires 的最小正值（最早到期者决定会话寿命）。
    """
    p = Path(path)
    if not p.exists():
        return {'source': label, 'status': 'missing', 'path': path}
    try:
        state = json.loads(p.read_text(encoding='utf-8'))
    except Exception as exc:
        return {'source': label, 'status': 'unreadable', 'error': str(exc)[:200], 'path': path}
    cookies = state.get('cookies') or []
    if storage_kind == 'sci99':
        expiry = _auth_token_expiry(cookies)
    else:
        expiries = [float(c['expires']) for c in cookies
                    if isinstance(c.get('expires'), (int, float))
                    and float(c.get('expires') or 0) > 0]
        expiry = min(expiries) if expiries else None
    if expiry is None:
        return {'source': label, 'status': 'unknown', 'path': path}
    remaining = expiry - time.time()
    warn_seconds = _credential_warn_seconds()
    if remaining <= 0:
        alert_credential(label, '登录态已过期',
                         detail=f'{path} 会话已于 {_fmt_ts(expiry)} 过期',
                         hint='请重新登录并覆盖会话文件')
        return {'source': label, 'status': 'expired', 'expires_at': _fmt_ts(expiry), 'path': path}
    if remaining <= warn_seconds:
        alert_credential(label, '登录态临期',
                         detail=f'{path} 会话将于 {_fmt_ts(expiry)} 过期'
                                f'（剩余 {remaining / 3600:.1f} 小时）',
                         hint='请在过期前重新登录刷新会话文件')
        return {'source': label, 'status': 'expiring', 'expires_at': _fmt_ts(expiry),
                'remaining_hours': round(remaining / 3600, 1), 'path': path}
    return {'source': label, 'status': 'ok', 'expires_at': _fmt_ts(expiry),
            'remaining_hours': round(remaining / 3600, 1), 'path': path}


async def check_credentials() -> dict:
    """巡检信源登录态：卓创 / S&P 会话文件有效期 + SMM 轻量登录探测，临期或失效即告警。

    供定时任务调用（POST /internal/health/credential）主动预警，
    与「被动失效即报」互补，避免登录态静默过期导致采集中断。
    """
    results = []
    # 卓创 SCI99：会话文件 JWT exp
    results.append(_check_state_expiry(SOURCE_NAME_SCI99, str(SCI99_STORAGE_FILE), 'sci99'))
    # S&P Global Connect：会话文件 cookie expires（与 connectors/spg_connect.py 同源）
    spg_path = os.environ.get('UMS_SPG_STATE') or _SPG_STATE_DEFAULT
    results.append(_check_state_expiry('S&P Global Connect', spg_path, 'spg'))
    # SMM：轻量登录探测
    if not ((SMM_COOKIE or '').strip() or ((SMM_USERNAME or '').strip() and (SMM_PASSWORD or '').strip())):
        results.append({'source': SOURCE_NAME_SMM, 'status': 'unconfigured'})
    else:
        try:
            async with httpx.AsyncClient(timeout=20, follow_redirects=True) as client:
                session = await build_session(client, SMM_USERNAME, SMM_PASSWORD, SMM_COOKIE)
            if session.warnings:
                detail = '；'.join(str(w) for w in session.warnings)[:300]
                results.append({'source': SOURCE_NAME_SMM, 'status': 'warning', 'detail': detail})
                alert_credential(SOURCE_NAME_SMM, '登录态异常', detail=detail,
                                 hint='请重新登录 SMM 刷新 Cookie（SMM_COOKIE）')
            else:
                results.append({'source': SOURCE_NAME_SMM, 'status': 'ok'})
        except Exception as exc:
            results.append({'source': SOURCE_NAME_SMM, 'status': 'error', 'error': str(exc)[:200]})
            alert_credential(SOURCE_NAME_SMM, '登录探测失败', detail=str(exc)[:300],
                             hint='请检查 SMM_COOKIE / 账号密码与网络')
    return {'checked_at': _iso(datetime.now(timezone.utc)), 'results': results}
