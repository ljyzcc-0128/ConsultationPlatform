"""WAF 分级对抗策略 + 登录态登记单元测试（只读，不发真实请求）。"""
from pathlib import Path

from core import login_state, waf

_SELECTORS_DIR = Path(__file__).resolve().parent.parent / 'selectors'


# ---- classify：分级推导 ----

def test_classify_default_t0():
    assert waf.tier_of({'source_code': 'CN-01'}) == 'T0'


def test_classify_t1_fetch_transport_curl():
    assert waf.tier_of({'fetch_transport': 'curl'}) == 'T1'


def test_classify_t1_verify_ssl_false():
    assert waf.tier_of({'verify_ssl': False}) == 'T1'


def test_classify_t2_js_render():
    assert waf.tier_of({'js_render': True}) == 'T2'


def test_classify_t3_archive_entry():
    cfg = {'entry_url': 'https://web.archive.org/web/20991231/https://x/'}
    assert waf.tier_of(cfg) == 'T3'


def test_classify_t4_no_bypass():
    assert waf.tier_of({'no_bypass': True}) == 'T4'


def test_classify_t4_policy_override():
    # INT-05 FERC：政府监管站，配置无绕行键，由政策覆盖判定为不对抗
    assert waf.tier_of({'source_code': 'INT-05'}) == 'T4'


def test_explicit_waf_tier_wins():
    # 显式声明优先级最高（覆盖任何推导信号）
    assert waf.tier_of({'waf_tier': 'T2', 'fetch_transport': 'curl'}) == 'T2'


def test_policy_override_beats_config_signal():
    # 政策覆盖（T4 不对抗）优先于配置信号，防止被判 T4 的源又被降级绕行
    assert waf.tier_of({'source_code': 'M-07', 'js_render': True}) == 'T4'


def test_classify_returns_signals_and_strategy():
    info = waf.classify({'fetch_transport': 'curl'})
    assert info['tier'] == 'T1'
    assert info['mode'] == 'transport'
    assert any('curl' in s for s in info['signals'])


# ---- audit：目录审计 ----

def test_audit_real_selectors_tiers():
    result = waf.audit(_SELECTORS_DIR)
    by_code = {s['source_code']: s for s in result['sources']}
    assert by_code['CN-01']['tier'] == 'T0'
    assert by_code['INT-01']['tier'] == 'T1'    # fetch_transport: curl
    assert by_code['CN-05']['tier'] == 'T1'     # verify_ssl: false
    assert by_code['CN-04']['tier'] == 'T2'     # js_render
    assert by_code['INT-10']['tier'] == 'T3'    # Wayback 归档
    assert by_code['INT-15']['tier'] == 'T3'
    assert by_code['INT-05']['tier'] == 'T4'    # 政策覆盖
    assert sum(result['summary'].values()) == len(result['sources'])
    assert set(result['catalog']) == {'T0', 'T1', 'T2', 'T3', 'T4'}


def test_audit_flags_inconsistency(tmp_path):
    (tmp_path / 'x.yaml').write_text(
        'source_code: X-01\nno_bypass: true\njs_render: true\n', encoding='utf-8')
    result = waf.audit(tmp_path)
    src = result['sources'][0]
    assert src['tier'] == 'T4'
    assert src['inconsistent'] is True
    assert result['inconsistent_count'] == 1


def test_audit_skips_unparsable_file(tmp_path):
    (tmp_path / 'bad.yaml').write_text('key: [unclosed\n', encoding='utf-8')
    result = waf.audit(tmp_path)
    assert result['sources'][0].get('error')


# ---- login_state：登录态登记 ----

def test_check_credentials_reports_booleans_without_secret(monkeypatch):
    monkeypatch.setenv('SMM_COOKIE', 'SECRET_TOKEN_VALUE')
    result = login_state.check_credentials()
    items = {i['code']: i for i in result['items']}
    assert items['SMM']['configured'] is True
    assert items['SMM']['available'] is True
    # 只报布尔与变量名，绝不回显任何凭据值
    assert 'SECRET_TOKEN_VALUE' not in str(result)


def test_check_credentials_unconfigured(monkeypatch):
    for name in ('SMM_COOKIE', 'SMM_USERNAME', 'SMM_PASSWORD'):
        monkeypatch.delenv(name, raising=False)
    result = login_state.check_credentials()
    items = {i['code']: i for i in result['items']}
    assert items['SMM']['configured'] is False
    assert items['SMM']['available'] is False


def test_check_credentials_account_alternative(monkeypatch):
    # 账号密码组合满足「已配置」（cookie 缺失时）
    monkeypatch.delenv('SMM_COOKIE', raising=False)
    monkeypatch.setenv('SMM_USERNAME', 'u')
    monkeypatch.setenv('SMM_PASSWORD', 'p')
    items = {i['code']: i for i in login_state.check_credentials()['items']}
    assert items['SMM']['configured'] is True


def test_restricted_sources_registered():
    codes = {s['code'] for s in login_state.restricted_sources()}
    assert {'INT-03', 'P-10'} <= codes


# ---- HTTP 只读端点 ----

def test_waf_plan_endpoint():
    from fastapi.testclient import TestClient
    import api.trigger as trigger_module

    resp = TestClient(trigger_module.app).get('/internal/waf-plan')
    assert resp.status_code == 200
    body = resp.json()
    assert 'waf' in body and 'login_state' in body and 'restricted_sources' in body
    assert body['waf']['summary']
    assert body['login_state']['summary']['total'] == len(body['login_state']['items'])
