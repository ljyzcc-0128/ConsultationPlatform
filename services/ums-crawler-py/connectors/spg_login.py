"""S&P Global Connect 会话自动获取（账密自动登录，SCI99 同款模式）。

背景（2026-12-25 实测）：Connect 门户鉴权 cookie（IHS_CONNECT_SESS_PROD 等 6 个）
全为会话级，Okta 服务端会话随浏览器会话回收（<1 天失效）——storage_state 只保
cookie 值救不了服务端会话；持久 profile 免密重登也不成立（重开仍跳登录页）。
自动化只有补凭据一条路。

会话获取三路（优先级从高到低，凭据只走环境变量，永不落盘/入日志）：
1) storage_state 会话仍有效 → 连接器直接复用（无额外开销）；
2) 失效且配置 UMS_SPG_USERNAME/UMS_SPG_PASSWORD → headless Playwright 自动走
   门户 Login 按钮 → Okta OIE 表单（identifier → Next → 密码 → 提交）；
   遇 Okta Verify 推送确认时等待手机点按（SPG_PUSH_WAIT_SEC，默认 90s），
   成功后导出新 storage_state（600 权限）并重试采集；
3) 未配置凭据 / 登录失败（验证码、密码错、推送超时）→ alert_credential 告警，
   人工兜底走 scripts/spg_login.py 或 scripts/spg_export_cdp.py。

登录流程选择器（2026-12-25 对站点实测）：门户落地页为「Login」按钮（无内嵌表单），
Okta OIE 表单为 input[name=identifier] → Next(input[type=submit]) →
credentials.passcode/密码框 → 提交；各步骤均保留旧版 Okta SIW 选择器兜底。

合规：仅使用本人合法会员账号授权访问，不绕验证码/挑战。
"""
import asyncio
import logging
import time
from pathlib import Path
from urllib.parse import urlparse

from core.alert import alert_credential
from settings import (SPG_ENTRY_URL, SPG_HEADFUL, SPG_PASSWORD, SPG_PROFILE_DIR,
                      SPG_PUSH_WAIT_SEC, SPG_STATE_FILE, SPG_USERNAME)

log = logging.getLogger(__name__)

# 门户落地页 Login 按钮（2026-12 实测：BUTTON type=submit text=Login / a#login）
_LOGIN_BUTTONS = ('button:has-text("Login")', 'a#login', 'a:has-text("Login")')
# Cookie 横幅（OneTrust）
_COOKIE_BANNER_BUTTONS = ('#onetrust-reject-all-handler', '#onetrust-accept-btn-handler',
                          'button:has-text("Reject Optional Cookies")',
                          'button:has-text("Accept Optional Cookies")')
# Okta OIE 表单（identifier/passcode），保留旧版 SIW 选择器兜底
_USERNAME_INPUTS = ('input[name="identifier"]', '#okta-signin-username',
                    'input[type="email"]', 'input#username')
_PASSWORD_INPUTS = ('input[name="credentials.passcode"]', '#okta-signin-password',
                    'input[type="password"]')
_SUBMIT_BUTTONS = ('input[type="submit"]', 'button[type="submit"]', '#okta-signin-submit')
# 推送确认阶段页面特征（Okta Verify / 输入码 / 推送）
_PUSH_MARKS = ('okta verify', 'enter your code', '推送', 'push notification')


class SpgLoginError(RuntimeError):
    """S&P 自动登录失败（凭据缺失/表单异常/推送超时等）。"""


def auto_login_available() -> bool:
    """账密凭据是否已配置（只判非空，不读取具体值）。"""
    return bool(SPG_USERNAME and SPG_PASSWORD)


def path_authed(url: str) -> bool:
    """URL path 进入 /gpe/ 应用页即视为登录成功。

    用 path 判断而非全文匹配：未登录跳转 URL 的 query 里含 encoded callingUrl
    （%2fgpe%2f），字面 '/gpe/' 不会误命中；query 中的 auth 字样亦不影响。
    """
    path = urlparse(url or '').path or ''
    return path.startswith('/gpe/')


def _dismiss_cookie_banner(page) -> None:
    for sel in _COOKIE_BANNER_BUTTONS:
        try:
            loc = page.locator(sel).first
            if loc.count() and loc.is_visible():
                loc.click()
                page.wait_for_timeout(800)
                return
        except Exception:
            continue


def _click_first(page, selectors: tuple[str, ...]) -> bool:
    for sel in selectors:
        try:
            loc = page.locator(sel).first
            if loc.count() and loc.is_visible():
                loc.click()
                page.wait_for_timeout(1500)
                return True
        except Exception:
            continue
    return False


def _fill_first(page, selectors: tuple[str, ...], value: str) -> bool:
    for sel in selectors:
        try:
            loc = page.locator(sel).first
            if loc.count() and loc.is_visible():
                loc.fill(value)
                return True
        except Exception:
            continue
    return False


def _export_state(ctx, out: Path) -> Path:
    ctx.storage_state(path=str(out))
    out.chmod(0o600)
    return out


def login_sync() -> Path:
    """账密自动登录（同步 Playwright，供线程池调用）→ 导出 storage_state；失败抛 SpgLoginError。"""
    from playwright.sync_api import sync_playwright

    profile = Path(SPG_PROFILE_DIR)
    profile.mkdir(parents=True, exist_ok=True)
    out = Path(SPG_STATE_FILE)
    out.parent.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as p:
        ctx = p.chromium.launch_persistent_context(
            str(profile), headless=not SPG_HEADFUL, viewport={'width': 1280, 'height': 900})
        try:
            page = ctx.pages[0] if ctx.pages else ctx.new_page()
            page.goto(SPG_ENTRY_URL, wait_until='commit', timeout=90000)
            # 等落地：直达 /gpe/（state 会话残留有效）或跳 /login
            for _ in range(20):
                page.wait_for_timeout(2000)
                if path_authed(page.url) or '/login' in page.url.lower():
                    break
            if path_authed(page.url):
                log.info('[spg] storage_state 会话仍有效，免登录复用')
                return _export_state(ctx, out)

            _dismiss_cookie_banner(page)
            if not _click_first(page, _LOGIN_BUTTONS):
                raise SpgLoginError(f'门户登录按钮未找到（url={page.url[:120]}）')
            page.wait_for_timeout(3000)
            if not _fill_first(page, _USERNAME_INPUTS, SPG_USERNAME):
                raise SpgLoginError(f'Okta 用户名输入框未找到（url={page.url[:120]}）')
            if not _click_first(page, _SUBMIT_BUTTONS):
                raise SpgLoginError('Okta Next 按钮未找到')
            page.wait_for_timeout(2000)
            if not _fill_first(page, _PASSWORD_INPUTS, SPG_PASSWORD):
                raise SpgLoginError(
                    f'Okta 密码输入框未找到（url={page.url[:120]}，站点可能已改版或前置了额外验证）')
            _click_first(page, _SUBMIT_BUTTONS)

            # 轮询登录结果：直达 /gpe/ 成功；推送确认等手机点按；超时失败
            deadline = time.monotonic() + 60 + SPG_PUSH_WAIT_SEC
            push_waited = False
            while time.monotonic() < deadline:
                page.wait_for_timeout(2000)
                if path_authed(page.url):
                    log.info('[spg] 自动登录成功，storage_state 已导出到 %s', out)
                    return _export_state(ctx, out)
                try:
                    low = page.content().lower()
                except Exception:
                    continue
                if not push_waited and any(m in low for m in _PUSH_MARKS):
                    push_waited = True
                    log.info('[spg] Okta Verify 推送确认阶段，等待手机点按（最长 %ds）',
                             SPG_PUSH_WAIT_SEC)
            raise SpgLoginError(
                f'登录未在时限内完成（url={page.url[:120]}，'
                f'{"推送确认超时未点按" if push_waited else "疑似验证码/密码错误/表单改版"}）')
        finally:
            ctx.close()


async def ensure_logged_in() -> Path:
    """自动登录入口（线程池执行同步 Playwright）；返回 state 文件路径；失败抛 SpgLoginError。"""
    if not auto_login_available():
        raise SpgLoginError('未配置 UMS_SPG_USERNAME/UMS_SPG_PASSWORD，无法自动登录')
    return await asyncio.to_thread(login_sync)


async def relogin_with_alert() -> bool:
    """带告警的重登：成功返回 True；失败发钉钉告警并返回 False（不抛，不阻断重试链路）。"""
    try:
        await ensure_logged_in()
        return True
    except Exception as exc:
        log.error('[spg] 自动登录失败: %s', exc)
        alert_credential('S&P Global Connect', '自动登录失败',
                         detail=str(exc)[:300],
                         hint='请人工运行 scripts/spg_login.py 或 scripts/spg_export_cdp.py 重新生成登录态')
        return False
