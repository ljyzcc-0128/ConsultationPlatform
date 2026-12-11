"""告警通道单元测试：加签、限流、去重、信源登录态告警、巡检入口（不发真实请求）。"""
import base64
import hashlib
import hmac
import logging
import urllib.parse

import core.alert as alert
from core.alert import DingTalkAlertHandler, credential_warn_hours


def _parse_query(url: str) -> dict:
    parts = urllib.parse.urlsplit(url)
    return dict(urllib.parse.parse_qsl(parts.query))


def _reference_sign(timestamp: str, secret: str) -> str:
    # query 经 parse_qsl 解码后会还原为裸 base64，故参考值同样返回未编码形式
    digest = hmac.new(secret.encode('utf-8'),
                      f'{timestamp}\n{secret}'.encode('utf-8'), hashlib.sha256).digest()
    return base64.b64encode(digest).decode('ascii')


def test_signed_url_contains_valid_sign():
    handler = DingTalkAlertHandler(
        webhook='https://oapi.dingtalk.com/robot/send?access_token=tok',
        secret='SECtestsecret')
    url = handler._signed_url()
    query = _parse_query(url)
    assert 'timestamp' in query and 'sign' in query
    assert query['sign'] == _reference_sign(query['timestamp'], 'SECtestsecret')


def test_no_secret_returns_raw_webhook():
    webhook = 'https://oapi.dingtalk.com/robot/send?access_token=tok'
    handler = DingTalkAlertHandler(webhook=webhook, secret='')
    assert handler._signed_url() == webhook


def test_rate_limit_drops_excess():
    handler = DingTalkAlertHandler(webhook='https://x', secret='', rate_limit_per_minute=2)
    with handler._lock:
        assert handler._rate_allow_locked() is True
        assert handler._rate_allow_locked() is True
        assert handler._rate_allow_locked() is False


def test_dedup_window_suppresses_repeat():
    handler = DingTalkAlertHandler(webhook='https://x', secret='', dedup_window_seconds=60)
    with handler._lock:
        assert handler._dedup_allow_locked('fp') is True
        assert handler._dedup_allow_locked('fp') is False


def test_alert_credential_builds_message_and_pushes():
    handler = DingTalkAlertHandler(webhook='https://x', secret='')
    captured = []
    handler.push = lambda title, markdown, fingerprint='': captured.append(
        (title, markdown, fingerprint))

    handler.alert_credential('SMM', '登录失效', detail='code 10060', hint='请重新登录')

    assert len(captured) == 1
    title, markdown, fingerprint = captured[0]
    assert title.startswith('[告警][信源登录态]')
    assert 'SMM' in title
    assert '10060' in markdown and '请重新登录' in markdown
    assert fingerprint.startswith('credential|SMM|')


def test_install_disabled_returns_none(monkeypatch):
    monkeypatch.delenv('UMS_ALERT_ENABLED', raising=False)
    monkeypatch.setattr(alert, '_handler', None)
    assert alert.install() is None


def test_install_enabled_attaches_handler(monkeypatch):
    monkeypatch.setenv('UMS_ALERT_ENABLED', 'true')
    monkeypatch.setenv('UMS_ALERT_WEBHOOK', 'https://oapi.dingtalk.com/robot/send?access_token=tok')
    monkeypatch.setattr(alert, '_handler', None)
    logger = logging.getLogger('tests.alert.install')
    handler = alert.install(logger)
    assert handler is not None and handler in logger.handlers


def test_credential_warn_hours_from_env(monkeypatch):
    monkeypatch.setenv('UMS_ALERT_CREDENTIAL_WARN_HOURS', '48')
    assert credential_warn_hours() == 48
    monkeypatch.delenv('UMS_ALERT_CREDENTIAL_WARN_HOURS', raising=False)
    assert credential_warn_hours() == 24


def test_credential_health_endpoint(monkeypatch):
    from fastapi.testclient import TestClient
    import api.trigger as trigger_module

    async def fake_check():
        return {'checked_at': 'x', 'results': [{'source': 'SMM', 'status': 'ok'}]}

    monkeypatch.setattr(trigger_module, 'check_credentials', fake_check)
    resp = TestClient(trigger_module.app).post('/internal/health/credential')
    assert resp.status_code == 200
    assert resp.json()['results'][0]['status'] == 'ok'
