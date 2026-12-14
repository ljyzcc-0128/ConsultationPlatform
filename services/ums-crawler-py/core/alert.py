"""统一钉钉群告警通道（ums-crawler 侧）。

与 Java 主服务共用同一「自定义机器人 Webhook」+ 加签，标题前缀 `[ums-crawler]` 区分来源。

能力对齐 Java 侧：
- ERROR 日志自动告警：`DingTalkAlertHandler` 挂到 root logger，仅放行 ERROR；
- 信源登录态告警：`alert_credential(source, reason, detail, hint)` 被动失效即报；
- 异步投递 + 滑动窗口限流 + 指纹去重，通道异常静默降级（只记日志）；
- 多环境：生产开启（UMS_ALERT_ENABLED=true），开发 / 本地默认关闭。

配置（环境变量）：
- UMS_ALERT_ENABLED                    总开关，默认 false
- UMS_ALERT_WEBHOOK                    群机器人 Webhook（仅环境变量）
- UMS_ALERT_SECRET                     加签密钥（为空时不加签）
- UMS_ALERT_RATE_LIMIT_PER_MINUTE      每分钟上限，默认 15
- UMS_ALERT_DEDUP_WINDOW_SECONDS       相同指纹去重窗口，默认 60
- UMS_ALERT_CREDENTIAL_WARN_HOURS       登录态临期预警窗口（小时），默认 24
"""
import base64
import hashlib
import hmac
import json
import logging
import os
import queue
import threading
import time
import urllib.parse
from collections import deque
from datetime import datetime

import httpx

log = logging.getLogger(__name__)

# 来源前缀（与 Java 侧 [ums-main] 对应）
SOURCE_PREFIX = '[ums-crawler]'
# 告警模块自身 logger 前缀：其日志不再触发告警，避免递归
_ALERT_LOGGER_PREFIX = 'core.alert'
# 指纹中 message 截取长度
_FINGERPRINT_MSG_LEN = 200
# 标题摘要截取长度
_SUMMARY_LEN = 60
# 异步队列上限（满则丢弃）
_QUEUE_MAXSIZE = 200


def _env_bool(name: str, default: bool = False) -> bool:
    return os.environ.get(name, str(default)).strip().lower() in ('1', 'true', 'yes', 'on')


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.environ.get(name, str(default)).strip())
    except (TypeError, ValueError):
        return default


def credential_warn_hours() -> int:
    """登录态临期预警窗口（小时）"""
    return _env_int('UMS_ALERT_CREDENTIAL_WARN_HOURS', 24)


def _truncate(value, max_len: int) -> str:
    value = '' if value is None else str(value)
    return value[:max_len]


def _now_str() -> str:
    return datetime.now().strftime('%Y-%m-%d %H:%M:%S')


class DingTalkAlertHandler(logging.Handler):
    """ERROR 日志 → 钉钉群机器人（异步、限流、去重、静默降级）。

    logging.Handler.emit 在业务线程同步回调，故发送动作交给自带的后台线程，避免阻塞
    事件循环 / 采集流程。告警通道自身异常只记日志，绝不向上抛。
    """

    def __init__(self, webhook: str, secret: str, prefix: str = SOURCE_PREFIX,
                 level: int = logging.ERROR, rate_limit_per_minute: int = 15,
                 dedup_window_seconds: int = 60, timeout: float = 5.0):
        super().__init__(level=level)
        self.webhook = (webhook or '').strip()
        self.secret = (secret or '').strip()
        self.prefix = prefix
        self.rate_limit_per_minute = max(1, rate_limit_per_minute)
        self.dedup_window_seconds = max(0, dedup_window_seconds)
        self.timeout = timeout

        self._queue: queue.Queue = queue.Queue(maxsize=_QUEUE_MAXSIZE)
        self._dedup: dict = {}
        self._timestamps: deque = deque()
        self._lock = threading.Lock()

        self._worker = threading.Thread(target=self._run, name='ums-alert-sender', daemon=True)
        self._worker.start()

    # ---------- logging.Handler ----------
    def emit(self, record: logging.LogRecord) -> None:
        try:
            if record.levelno < self.level:
                return
            if record.name and record.name.startswith(_ALERT_LOGGER_PREFIX):
                return
            message = record.getMessage()
            summary = _truncate(message.split('\n', 1)[0], _SUMMARY_LEN) or '(无消息)'
            title = f'[告警][ERROR] {self.prefix} {summary}'
            md = self._format_error(record, message)
            fingerprint = f'error|{record.name}|{_truncate(message, _FINGERPRINT_MSG_LEN)}'
            self.push(title, md, fingerprint)
        except Exception:  # 告警失败不影响业务日志
            self.handleError(record)

    # ---------- 对外发送 ----------
    def push(self, title: str, markdown: str, fingerprint: str = '') -> None:
        """入队一条告警（限流 + 去重 + 异步发送）。"""
        with self._lock:
            if not self._rate_allow_locked():
                log.warning('[alert] 告警被限流丢弃（>%d 条/分钟）: %s',
                            self.rate_limit_per_minute, title)
                return
            if not self._dedup_allow_locked(fingerprint):
                return
        try:
            self._queue.put_nowait((title, markdown))
        except queue.Full:
            log.warning('[alert] 告警队列已满，丢弃: %s', title)

    def alert_credential(self, source: str, reason: str, detail: str = '',
                         hint: str = '') -> None:
        """信源登录态告警（被动失效 / 主动临期）。"""
        title = f'[告警][信源登录态] {self.prefix} {source}'
        md = (
            f'### {title}\n'
            f'> 时间: {_now_str()}\n'
            f'> 信源: {source}\n'
            f'> 原因: {reason}\n'
            f'> 详情: {detail or "-"}\n'
            f'> 处理建议: {hint or "-"}'
        )
        fingerprint = f'credential|{source}|{reason}'
        self.push(title, md, fingerprint)

    def alert_crawl_failure(self, source: str, reason: str, detail: str = '',
                            hint: str = '') -> None:
        """信源采集失败告警（列表/推送失败，或失败占比超阈值）。"""
        title = f'[告警][采集失败] {self.prefix} {source}'
        md = (
            f'### {title}\n'
            f'> 时间: {_now_str()}\n'
            f'> 信源: {source}\n'
            f'> 原因: {reason}\n'
            f'> 详情: {detail or "-"}\n'
            f'> 处理建议: {hint or "-"}'
        )
        fingerprint = f'crawl_failure|{source}|{reason}'
        self.push(title, md, fingerprint)

    # ---------- 内部 ----------
    def _format_error(self, record: logging.LogRecord, message: str) -> str:
        summary = _truncate(message.split('\n', 1)[0], _SUMMARY_LEN) or '(无消息)'
        title = f'[告警][ERROR] {self.prefix} {summary}'
        lines = [
            f'### {title}',
            f'> 时间: {_now_str()}',
            f'> Logger: {record.name}',
            f'> 消息: {message}',
        ]
        if record.exc_info:
            stack = logging.Formatter().formatException(record.exc_info)
            stack_lines = stack.split('\n')[:15]
            lines.append('')
            lines.append('**堆栈(前15行):**')
            lines.append('```')
            lines.extend(stack_lines)
            lines.append('```')
        return '\n'.join(lines)

    def _rate_allow_locked(self) -> bool:
        now = time.time()
        window_start = now - 60
        while self._timestamps and self._timestamps[0] < window_start:
            self._timestamps.popleft()
        if len(self._timestamps) >= self.rate_limit_per_minute:
            return False
        self._timestamps.append(now)
        return True

    def _dedup_allow_locked(self, fingerprint: str) -> bool:
        if not fingerprint or self.dedup_window_seconds <= 0:
            return True
        now = time.time()
        last = self._dedup.get(fingerprint)
        if last is not None and now - last < self.dedup_window_seconds:
            return False
        if len(self._dedup) > 1000:
            cutoff = now - self.dedup_window_seconds
            self._dedup = {k: v for k, v in self._dedup.items() if v >= cutoff}
        self._dedup[fingerprint] = now
        return True

    def _run(self) -> None:
        with httpx.Client(timeout=self.timeout) as client:
            while True:
                title, markdown = self._queue.get()
                try:
                    self._send(client, title, markdown)
                except Exception as exc:  # 通道异常静默降级
                    log.warning('[alert] 钉钉告警发送异常: %s', exc)
                finally:
                    self._queue.task_done()

    def _send(self, client: httpx.Client, title: str, markdown: str) -> None:
        if not self.webhook:
            log.warning('[alert] 未配置 UMS_ALERT_WEBHOOK，本次告警丢弃: %s', title)
            return
        url = self._signed_url()
        body = {
            'msgtype': 'markdown',
            'markdown': {'title': title, 'text': markdown},
        }
        resp = client.post(url, content=json.dumps(body, ensure_ascii=False),
                           headers={'Content-Type': 'application/json'})
        if resp.status_code < 200 or resp.status_code >= 300:
            log.warning('[alert] 钉钉告警发送失败 status=%s body=%s',
                        resp.status_code, _truncate(resp.text, 300))
            return
        try:
            payload = resp.json()
        except Exception:
            return
        if payload.get('errcode', -1) != 0:
            log.warning('[alert] 钉钉告警发送失败 errcode=%s errmsg=%s',
                        payload.get('errcode'), payload.get('errmsg', 'unknown'))

    def _signed_url(self) -> str:
        if not self.secret:
            return self.webhook
        timestamp = str(int(time.time() * 1000))
        string_to_sign = f'{timestamp}\n{self.secret}'
        digest = hmac.new(self.secret.encode('utf-8'),
                          string_to_sign.encode('utf-8'), hashlib.sha256).digest()
        sign = urllib.parse.quote_plus(base64.b64encode(digest))
        sep = '&' if '?' in self.webhook else '?'
        return f'{self.webhook}{sep}timestamp={timestamp}&sign={sign}'


# 全局单例 handler（进程级）
_handler: DingTalkAlertHandler | None = None
_install_lock = threading.Lock()


def install(logger: logging.Logger | None = None) -> DingTalkAlertHandler | None:
    """按环境变量安装全局告警 handler 到 root logger（幂等）。

    未启用（UMS_ALERT_ENABLED!=true）时返回 None，不挂载。
    """
    global _handler
    if not _env_bool('UMS_ALERT_ENABLED', False):
        return None
    with _install_lock:
        if _handler is not None:
            return _handler
        handler = DingTalkAlertHandler(
            webhook=os.environ.get('UMS_ALERT_WEBHOOK', ''),
            secret=os.environ.get('UMS_ALERT_SECRET', ''),
            rate_limit_per_minute=_env_int('UMS_ALERT_RATE_LIMIT_PER_MINUTE', 15),
            dedup_window_seconds=_env_int('UMS_ALERT_DEDUP_WINDOW_SECONDS', 60),
        )
        target = logger or logging.getLogger()
        target.addHandler(handler)
        _handler = handler
        logging.getLogger(_ALERT_LOGGER_PREFIX).info(
            '[alert] 钉钉告警 handler 已挂载到 root logger（级别 ≥ ERROR）')
        return handler


def alert_credential(source: str, reason: str, detail: str = '', hint: str = '') -> None:
    """上报信源登录态告警（未启用或未安装时安全 no-op）。"""
    handler = _handler
    if handler is None:
        log.info('[alert] 未启用告警通道，信源登录态告警仅记日志: %s / %s / %s',
                 source, reason, detail)
        return
    handler.alert_credential(source, reason, detail, hint)


def alert_crawl_failure(source: str, reason: str, detail: str = '', hint: str = '') -> None:
    """上报信源采集失败告警（未启用或未安装时安全 no-op）。"""
    handler = _handler
    if handler is None:
        log.info('[alert] 未启用告警通道，采集失败告警仅记日志: %s / %s / %s',
                 source, reason, detail)
        return
    handler.alert_crawl_failure(source, reason, detail, hint)
