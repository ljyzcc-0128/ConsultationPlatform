"""SMM 上海有色网采集（platform.smm.cn 数据中台）。

严格按「资讯来源汇总 v0.1」文档的 4 张截图划定抓取边界，不多抓：
- 图1 price.smm.cn 现货价格：铜 / 铝 / SPA-H / Q235B / 镀锌板 / 冷轧板 / 热轧板（周均价 + 月均价）
- 图2 数据库-新能源-锂矿：价格（仅 锂辉石精矿 / 澳矿 / 津巴布韦 5% / 5.5% / 6%）+ 产量 + 供需平衡 + 库存
- 图3 数据库-碳酸锂：SMM 社会面碳酸锂库存统计及细分
- 图4 数据库-碳酸锂：碳酸锂产量及开工率

协议（2026-12-09 逆向官方前端 bundle 并实测）：
1) 登录 POST {SMM_LOGIN_URL}（platform.smm.cn/usercenter/4.0/auth）
   表单 user_name / password=md5(明文) / source=web / device=UUID / oa=01xwb /
   source_link / user_agent / ip → 返回 data.token（JWT）
2) 取数 POST {SMM_DATA_URL}?token=<JWT>，Content-Type: application/x-www-form-urlencoded
   body: param=<hex>
   - plaintext = "quota_ids=<q>&start_date=YYYY-MM-DD&end_date=YYYY-MM-DD"
     其中 <q> = 各指标对象 json.dumps 后 urllib.parse.quote(safe="")，用字面逗号连接
   - hex = AES-CBC(key=iv=b"dataprocenteraes", pkcs7pad(plaintext)).hex()
3) 响应 HTTP body 直接是一段 hex 字符串 → AES-CBC 解密 → gunzip（magic 1f 8b）
   → protobuf RespQuotaDataComplex
   - field1 = codeMsg {1:int code, 2:str msg}（0=成功；10066=访问设备已超限制；10060=登录过期）
   - field2 = field[]（每个配额的元信息：quota_id/quota_name/unit/frequency/precision…）
   - field3 = content[]（数据行：date + data[]，data 项含 quota_id / value / date）

检索元数据接口（quota/query）不受设备限制，可用于核对 quota_id；仅取数接口受 10066 约束。
metric 编码即 Java 侧 series code（cp_indicator_series.code），单一事实源在本文件。

⚠️ 口径待账号侧核对（当前会员账号绑定的取数设备已超上限，无法端到端校验）：
- SPA-H 在 SMM 检索接口 0 命中（quota_id 暂空，运行时跳过并告警）
- Q235B 目前 SMM 仅提供日度现货价，周/月均值为本文件按日度自行聚合
"""
import gzip
import hashlib
import json
import logging
import os
import uuid
from dataclasses import dataclass
from datetime import date as date_cls, datetime, timedelta
from urllib.parse import quote

import httpx
from Crypto.Cipher import AES
from Crypto.Util.Padding import pad, unpad

from settings import (SMM_AES_KEY, SMM_BASE_URL, SMM_CLIENT_IP, SMM_CLIENT_UA,
                      SMM_DATA_URL, SMM_DEVICE_FILE, SMM_DEVICE_ID, SMM_LOGIN_URL,
                      SMM_OA, SMM_PASSWORD, SMM_UA, SMM_USERNAME)

from supplychain.message import QuoteEntry

log = logging.getLogger(__name__)

# 周期 → 默认回看天数（供前端画趋势；官网周/月指标随发随取，无需回溯交易日）
DEFAULT_LOOKBACK_DAYS = {'daily': 400, 'weekly': 900, 'monthly': 2200}

# 指标定义（code → 定义）。单一事实源：metric_code 即 Java 侧 series code。
# quota_id 来自 SMM 检索接口（quota/query）实测；period=原生发布周期；
# aggregate=日度股本指标需在采集侧聚合的周期（weekly/monthly，None=用原生值）。
METRICS = {
    # ---- 图1 price.smm.cn 现货价格：铜/铝（原生周/月均价）----
    'smm-cu-spot-weekly': {
        'name': 'SMM 1#电解铜周均价', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': 'j00182832',
        'quota_name': 'SMM: 1#电解铜 - 平均价: 周度',
        'quota_name_en': 'SMM 1# Electrolytic Copper - Average Price'},
    'smm-cu-spot-monthly': {
        'name': 'SMM 1#电解铜月均价', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': 'j00182833',
        'quota_name': 'SMM: 1#电解铜 - 平均价: 月度',
        'quota_name_en': 'SMM 1# Electrolytic Copper - Average Price'},
    'smm-al-spot-weekly': {
        'name': 'SMM A00铝周均价', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': 'j02762987',
        'quota_name': 'SMM: A00铝 - 周平均价',
        'quota_name_en': 'SMM A00 Aluminum - Weekly Average Price'},
    'smm-al-spot-monthly': {
        'name': 'SMM A00铝月均价', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': 'j02762988',
        'quota_name': 'SMM: A00铝 - 月平均价',
        'quota_name_en': 'SMM A00 Aluminum - Monthly Average Price'},

    # ---- 图1 钢材板卷价格指数（SMM 仅日度 → 采集侧聚合周/月）----
    'smm-galvanized-weekly': {
        'name': '镀锌板价格指数周均价（SMM）', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': 's20003185', 'aggregate': 'weekly',
        'quota_name': 'SMM: 镀锌板卷价格指数: 日度',
        'quota_name_en': 'SMM Galvanized Coil Price Index'},
    'smm-galvanized-monthly': {
        'name': '镀锌板价格指数月均价（SMM）', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': 's20003185', 'aggregate': 'monthly',
        'quota_name': 'SMM: 镀锌板卷价格指数: 日度',
        'quota_name_en': 'SMM Galvanized Coil Price Index'},
    'smm-coldrolled-weekly': {
        'name': '冷轧板价格指数周均价（SMM）', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': 's20003174', 'aggregate': 'weekly',
        'quota_name': 'SMM: 冷轧板卷价格指数: 日度',
        'quota_name_en': 'SMM Cold-Rolled Coil Price Index'},
    'smm-coldrolled-monthly': {
        'name': '冷轧板价格指数月均价（SMM）', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': 's20003174', 'aggregate': 'monthly',
        'quota_name': 'SMM: 冷轧板卷价格指数: 日度',
        'quota_name_en': 'SMM Cold-Rolled Coil Price Index'},
    'smm-hotrolled-weekly': {
        'name': '热轧板价格指数周均价（SMM）', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': 's20003160', 'aggregate': 'weekly',
        'quota_name': 'SMM: 热轧板卷价格指数: 日度',
        'quota_name_en': 'SMM Hot-Rolled Coil Price Index'},
    'smm-hotrolled-monthly': {
        'name': '热轧板价格指数月均价（SMM）', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': 's20003160', 'aggregate': 'monthly',
        'quota_name': 'SMM: 热轧板卷价格指数: 日度',
        'quota_name_en': 'SMM Hot-Rolled Coil Price Index'},
    'smm-q235b-weekly': {
        'name': 'Q235B 现货周均价（SMM）', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': 's20155328', 'aggregate': 'weekly',
        'quota_name': 'SMM: 普碳 Q235B: 现货价格: 日度',
        'quota_name_en': 'SMM Q235B Carbon Steel - Spot Price'},
    'smm-q235b-monthly': {
        'name': 'Q235B 现货月均价（SMM）', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': 's20155328', 'aggregate': 'monthly',
        'quota_name': 'SMM: 普碳 Q235B: 现货价格: 日度',
        'quota_name_en': 'SMM Q235B Carbon Steel - Spot Price'},
    # SPA-H：SMM 检索 0 命中，quota_id 暂空 → 运行时跳过并告警（待账号侧确认命名）
    'smm-spah-weekly': {
        'name': 'SPA-H 耐候钢周均价（SMM）', 'unit': '元/吨', 'period': 'weekly',
        'quota_id': '', 'quota_name': 'SPA-H 耐候钢', 'quota_name_en': 'SPA-H Weathering Steel'},
    'smm-spah-monthly': {
        'name': 'SPA-H 耐候钢月均价（SMM）', 'unit': '元/吨', 'period': 'monthly',
        'quota_id': '', 'quota_name': 'SPA-H 耐候钢', 'quota_name_en': 'SPA-H Weathering Steel'},

    # ---- 图2 锂矿 · 价格（仅 5 个口径）----
    'smm-lioh-cif': {
        'name': '锂辉石精矿 CIF 中国 现货均价（SMM）', 'unit': '美元/吨', 'period': 'daily',
        'quota_id': 's20021032',
        'quota_name': 'SMM: 锂辉石精矿(CIF中国): 平均价: 日度',
        'quota_name_en': 'SMM Spodumene Concentrate CIF China'},
    'smm-lioh-aus': {
        'name': '澳大利亚锂辉石精矿现货均价（SMM）', 'unit': '美元/吨', 'period': 'daily',
        'quota_id': 's22715123',
        'quota_name': 'SMM: 澳大利亚锂辉石精矿(CIF中国): 现货平均价',
        'quota_name_en': 'SMM Australian Spodumene Concentrate CIF China'},
    'smm-lioh-zim-5': {
        'name': '津巴布韦锂辉石精矿(5%)均价（SMM）', 'unit': '美元/吨', 'period': 'weekly',
        'quota_id': 's22790673',
        'quota_name': 'SMM: 津巴布韦锂辉石精矿(5%): 平均价: 周度',
        'quota_name_en': 'SMM Zimbabwe Spodumene Concentrate 5%'},
    'smm-lioh-zim-55': {
        'name': '津巴布韦锂辉石精矿(5.5%)均价（SMM）', 'unit': '美元/吨', 'period': 'weekly',
        'quota_id': 's22790668',
        'quota_name': 'SMM: 津巴布韦锂辉石精矿(5.5%): 平均价: 周度',
        'quota_name_en': 'SMM Zimbabwe Spodumene Concentrate 5.5%'},
    'smm-lioh-zim-6': {
        'name': '津巴布韦锂辉石精矿(6%)均价（SMM）', 'unit': '美元/吨', 'period': 'weekly',
        'quota_id': 's22790663',
        'quota_name': 'SMM: 津巴布韦锂辉石精矿(6%): 平均价: 周度',
        'quota_name_en': 'SMM Zimbabwe Spodumene Concentrate 6%'},

    # ---- 图2 锂矿 · 供需平衡（月度，LCE 万吨）----
    'smm-li-supply': {
        'name': '锂矿产量（SMM，LCE）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12752210', 'quota_name': '锂矿供需平衡: 产量'},
    'smm-li-demand': {
        'name': '锂矿需求（SMM，LCE）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12752211', 'quota_name': '锂矿供需平衡: 需求'},
    'smm-li-import': {
        'name': '锂矿进口（SMM，LCE）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12752209', 'quota_name': '锂矿供需平衡: 进口'},
    'smm-li-export': {
        'name': '锂矿出口（SMM，LCE）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12752212', 'quota_name': '锂矿供需平衡: 出口'},
    'smm-li-balance': {
        'name': '锂矿供需平衡（SMM，LCE）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12752208', 'quota_name': '锂矿供需平衡: 平衡'},

    # ---- 图2 锂矿 · 产量 / 库存（月度，LCE 万吨）----
    'smm-li-mine-output': {
        'name': '锂云母矿山总产量（SMM）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12756591', 'quota_name': '锂云母矿山总产量'},
    'smm-li-mine-inv': {
        'name': '锂矿样本库存: 矿山（SMM）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12854890', 'quota_name': '锂矿样本库存: 矿山'},
    'smm-li-salt-inv': {
        'name': '锂矿样本库存: 锂盐厂（SMM）', 'unit': '万吨', 'period': 'monthly',
        'quota_id': 'a12797968', 'quota_name': '锂矿样本库存: 锂盐厂'},

    # ---- 图3 碳酸锂 · 库存统计及细分（周度）----
    'smm-lc-inv-social': {
        'name': 'SMM 社会面碳酸锂库存', 'unit': '万吨', 'period': 'weekly',
        'quota_id': 'a12795935', 'quota_name': '碳酸锂样本社会库存: 总计'},
    'smm-lc-inv-upstream': {
        'name': '碳酸锂库存: 上游（SMM）', 'unit': '万吨', 'period': 'weekly',
        'quota_id': 'a12885903', 'quota_name': '碳酸锂样本库存: 上游'},
    'smm-lc-inv-cathode': {
        'name': '碳酸锂库存: 正极厂（SMM）', 'unit': '万吨', 'period': 'weekly',
        'quota_id': 'a12885904', 'quota_name': '碳酸锂样本库存: 正极厂'},
    'smm-lc-inv-trade': {
        'name': '碳酸锂库存: 贸易及其他（SMM）', 'unit': '万吨', 'period': 'weekly',
        'quota_id': 'a12885905', 'quota_name': '碳酸锂样本库存: 贸易及其他'},
    'smm-lc-inv-total': {
        'name': '碳酸锂库存: 总计（SMM）', 'unit': '万吨', 'period': 'weekly',
        'quota_id': 'a12885907', 'quota_name': '碳酸锂样本库存: 总计'},

    # ---- 图4 碳酸锂 · 产量（周度）----
    'smm-lc-out-spod': {
        'name': '碳酸锂产量: 锂辉石（SMM）', 'unit': '吨', 'period': 'weekly',
        'quota_id': 'a12723865', 'quota_name': '碳酸锂产量: 锂辉石'},
    'smm-lc-out-lepid': {
        'name': '碳酸锂产量: 锂云母（SMM）', 'unit': '吨', 'period': 'weekly',
        'quota_id': 'a12723866', 'quota_name': '碳酸锂产量: 锂云母'},
    'smm-lc-out-brine': {
        'name': '碳酸锂产量: 盐湖（SMM）', 'unit': '吨', 'period': 'weekly',
        'quota_id': 'a12723867', 'quota_name': '碳酸锂产量: 盐湖'},
    'smm-lc-out-recycle': {
        'name': '碳酸锂产量: 回收料（SMM）', 'unit': '吨', 'period': 'weekly',
        'quota_id': 'a12754398', 'quota_name': '碳酸锂产量: 回收料'},
    'smm-lc-out-total': {
        'name': '碳酸锂产量: 总计（SMM）', 'unit': '吨', 'period': 'weekly',
        'quota_id': 'a10181063', 'quota_name': '碳酸锂产量: 总计'},

    # ---- 图4 碳酸锂 · 开工率（周度，%）----
    'smm-lc-rate-spod': {
        'name': '碳酸锂开工率: 锂辉石（SMM）', 'unit': '%', 'period': 'weekly',
        'quota_id': 'a12723868', 'quota_name': '碳酸锂开工率: 锂辉石'},
    'smm-lc-rate-lepid': {
        'name': '碳酸锂开工率: 锂云母（SMM）', 'unit': '%', 'period': 'weekly',
        'quota_id': 'a12723869', 'quota_name': '碳酸锂开工率: 锂云母'},
    'smm-lc-rate-brine': {
        'name': '碳酸锂开工率: 盐湖（SMM）', 'unit': '%', 'period': 'weekly',
        'quota_id': 'a12723870', 'quota_name': '碳酸锂开工率: 盐湖'},
    'smm-lc-rate-recycle': {
        'name': '碳酸锂开工率: 回收料（SMM）', 'unit': '%', 'period': 'weekly',
        'quota_id': 'a12754400', 'quota_name': '碳酸锂开工率: 回收料'},
    'smm-lc-rate-total': {
        'name': '碳酸锂开工率: 总计（SMM）', 'unit': '%', 'period': 'weekly',
        'quota_id': 'a12754399', 'quota_name': '碳酸锂开工率: 总计'},
}

# protobuf 字段号 → 名称（google-protobuf 生成代码提取，wire format 解析用）
_TITLE_FIELDS = {1: 'quota_id', 2: 'quota_name', 3: 'unit', 4: 'frequency', 5: 'value_type',
                 6: 'perm_state', 7: 'is_trail', 8: 'state_desc', 9: 'precision',
                 10: 'calc_type', 11: 'data_state', 12: 'data_start', 13: 'data_latest',
                 14: 'mark', 15: 'source', 16: 'country', 17: 'currency', 18: 'tags',
                 19: 'list_order', 20: 'refer_info'}
_ITEM_FIELDS = {1: 'value', 2: 'relation_value', 3: 'state', 4: 'date', 5: 'state_desc',
                6: 'mark', 7: 'quota_id', 8: 'create', 9: 'latest', 10: 'data_flag',
                11: 'relations', 12: 'as_count', 13: 'as_sum', 14: 'as_origin',
                15: 'precision', 16: 'format_value'}
# 业务码 → 含义（供告警可读化）
_BUSINESS_CODE = {0: '成功', 10060: '登录状态已过期', 10066: '访问设备已超限制'}


class SmmLoginError(Exception):
    """登录态失效 / 数据权限受限（cookie 过期、认证失败、10066 设备超限）——
    调用方记为采集失败，不 crash。"""


@dataclass
class SmmSession:
    """SMM 会话凭据与建立过程告警；token 由 4.0/auth 现取现用"""
    headers: dict
    warnings: list
    token: str = ''


# ---------------------------------------------------------------- 加解密 / protobuf

def _aes_cipher():
    key = SMM_AES_KEY.encode('utf-8')
    return AES.new(key, AES.MODE_CBC, key)


def _encrypt_param(plaintext: str) -> str:
    """plaintext → 十六进制密文（AES-CBC，key=iv，PKCS7 填充）"""
    return _aes_cipher().encrypt(pad(plaintext.encode('utf-8'), 16)).hex()


def _decrypt_body(hex_body: str) -> bytes:
    """响应 hex → AES 解密 → gunzip → protobuf 字节。"""
    raw = unpad(_aes_cipher().decrypt(bytes.fromhex(hex_body.strip())), 16)
    if raw[:2] == b'\x1f\x8b':  # gzip magic
        return gzip.decompress(raw)
    return raw


def _read_varint(buf: bytes, pos: int) -> tuple:
    result = shift = 0
    while True:
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not (b & 0x80):
            return result, pos
        shift += 7


def _iter_fields(buf: bytes):
    """遍历 protobuf 顶层字段 → (field_no, wire_type, value)"""
    pos, n = 0, len(buf)
    while pos < n:
        tag, pos = _read_varint(buf, pos)
        field, wire = tag >> 3, tag & 7
        if wire == 0:
            val, pos = _read_varint(buf, pos)
        elif wire == 2:
            ln, pos = _read_varint(buf, pos)
            val = buf[pos:pos + ln]
            pos += ln
        elif wire == 5:
            val = buf[pos:pos + 4]
            pos += 4
        elif wire == 1:
            val = buf[pos:pos + 8]
            pos += 8
        else:
            raise ValueError(f'protobuf 未知 wire type={wire}')
        yield field, wire, val


def _text(v) -> str:
    return v.decode('utf-8', 'replace') if isinstance(v, (bytes, bytearray)) else str(v)


def _to_float(v):
    """容忍千分位逗号/多余空白的数值解析；非数值返回 None"""
    if v is None or v == '':
        return None
    try:
        return float(str(v).replace(',', '').strip())
    except (TypeError, ValueError):
        return None


def _parse_item(buf: bytes) -> dict:
    """QuotaDataItem → {value, date, quota_id, ...}"""
    out = {}
    for field, wire, val in _iter_fields(buf):
        out[_ITEM_FIELDS.get(field, field)] = _text(val) if wire == 2 else val
    return out


def parse_complex(proto: bytes) -> dict:
    """RespQuotaDataComplex → {code, msg, series: {quota_id: {title, points:[(date,val)]}}}"""
    code, msg, series = None, '', {}
    for field, wire, val in _iter_fields(proto):
        if field == 1 and wire == 2:  # codeMsg
            for f2, w2, v2 in _iter_fields(val):
                if f2 == 1:
                    code = v2
                elif f2 == 2 and w2 == 2:
                    msg = _text(v2)
        elif field == 2 and wire == 2:  # title[]
            title = {_TITLE_FIELDS.get(f2, f2): (_text(v2) if w2 == 2 else v2)
                     for f2, w2, v2 in _iter_fields(val)}
            series.setdefault(str(title.get('quota_id', '')), {})['title'] = title
        elif field == 3 and wire == 2:  # content[]（数据行）
            row_date = None
            items = []
            for f2, w2, v2 in _iter_fields(val):
                if f2 == 2 and w2 == 2:
                    row_date = _text(v2)
                elif f2 == 3 and w2 == 2:
                    items.append(_parse_item(v2))
            for item in items:
                qid = str(item.get('quota_id') or '')
                date = item.get('date') or row_date or ''
                value = _to_float(item.get('value'))
                if not qid or not date or value is None:
                    continue
                series.setdefault(qid, {}).setdefault('points', []).append((date, value))
    return {'code': code, 'msg': msg, 'series': series}


# ---------------------------------------------------------------- 登录 / 会话

def _mask(v: str) -> str:
    """敏感字段脱敏：仅保留前 4 位，避免 token/凭据泄露到日志"""
    v = str(v or '')
    return v[:4] + '****' if len(v) > 4 else '****'


def _resolve_device_id() -> str:
    """设备 UUID：优先环境变量；否则读/写持久化文件，保证容器重启不变（设备绑定计数）"""
    if SMM_DEVICE_ID.strip():
        return SMM_DEVICE_ID.strip()
    try:
        if os.path.exists(SMM_DEVICE_FILE):
            return open(SMM_DEVICE_FILE).read().strip()
        dev = str(uuid.uuid4())
        with open(SMM_DEVICE_FILE, 'w') as f:
            f.write(dev)
        log.info('[smm-auth] 已生成设备 UUID 并持久化到 %s（建议固化为 SMM_DEVICE_ID '
                 '环境变量）', SMM_DEVICE_FILE)
        return dev
    except OSError as exc:
        log.warning('[smm-auth] 设备文件读写失败(%s)，本次用临时 UUID', exc)
        return str(uuid.uuid4())


def _log_http(resp: httpx.Response, sent_data: dict | None = None) -> None:
    """打印 SMM 网站请求/响应执行日志：完整 URL、请求头（脱敏）、请求体、响应体（截断）"""
    try:
        req = resp.request
        log.info('[smm-http] >>> %s %s', req.method, req.url)
        hdrs = {k: (_mask(v) if k.lower() in ('cookie', 'authorization') else v)
                for k, v in req.headers.items()}
        log.info('[smm-http] >>> 请求头: %s', hdrs)
        if sent_data is not None:
            log.info('[smm-http] >>> 请求体: %s', sent_data)
        body = resp.text[:500]
        log.info('[smm-http] <<< 响应 HTTP %s content-type=%s body=%s',
                 resp.status_code, resp.headers.get('content-type', ''), body)
    except Exception as exc:  # 日志打印自身失败不影响采集
        log.warning('[smm-http] 日志打印异常: %s', exc)


def _cookie_token(cookie: str) -> str:
    """从导出的会话 cookie 中提取 SMM_auth_token（数据接口鉴权用）"""
    for part in cookie.split(';'):
        k, _, v = part.strip().partition('=')
        if k.strip() == 'SMM_auth_token':
            return v.strip()
    return ''


async def _api_login(client: httpx.AsyncClient, username: str, password: str,
                     warnings: list) -> str | None:
    """SMM 4.0/auth 一步认证：md5 密码换取 JWT token（现取现用）。
    失败仅追加告警返回 None（不阻塞采集链路）。"""
    device_id = _resolve_device_id()
    login_data = {
        'user_name': username,
        'password': hashlib.md5(password.encode('utf-8')).hexdigest(),
        'source': 'web',
        'device': device_id,
        'oa': SMM_OA,
        'source_link': SMM_BASE_URL,
        'user_agent': SMM_CLIENT_UA,
        'ip': SMM_CLIENT_IP,
    }
    headers = {'User-Agent': SMM_UA,
               'Accept': 'application/json, text/plain, */*',
               'Origin': 'https://user.smm.cn',
               'Referer': 'https://user.smm.cn/login',
               'Cookie': f'SMM_device_id={device_id}'}
    try:
        log.info('[smm-auth] POST %s（user=%s）', SMM_LOGIN_URL, _mask(username))
        resp = await client.post(SMM_LOGIN_URL, data=login_data, headers=headers)
        _log_http(resp, sent_data={**login_data, 'password': _mask(login_data['password']),
                                   'user_name': _mask(username)})
        resp.raise_for_status()
        payload = resp.json()
        if payload.get('code') != 0 or not (payload.get('data') or {}).get('token'):
            msg = (f'SMM 登录失败 code={payload.get("code")} msg={payload.get("msg")} '
                   f'（10004=账号密码错误；每小时错误上限 10 次，勿连续重试）')
            log.warning('[smm-auth] %s', msg)
            warnings.append(msg)
            return None
        token = payload['data']['token']
        log.info('[smm-auth] 登录成功 token=%s', _mask(token))
        return token
    except Exception as exc:
        msg = f'SMM 登录异常: {str(exc)[:200]}'
        log.warning('[smm-auth] %s', msg)
        warnings.append(msg)
        return None


async def build_session(client: httpx.AsyncClient,
                        username: str, password: str, cookie: str) -> SmmSession:
    """构建 SMM 会话：cookie 注入优先（并尽量从中解析 JWT）；否则账号密码走 4.0/auth
    现取 token；均失败仅告警降级（数据接口需 token，缺失时取数会明确报错）。"""
    warnings: list = []
    if cookie.strip():
        token = _cookie_token(cookie)
        log.info('[smm-auth] 使用 SMM_COOKIE 注入会话（cookie=%s token=%s）',
                 _mask(cookie), _mask(token) if token else '未解析到')
        return SmmSession(headers={'Cookie': cookie.strip()}, warnings=warnings, token=token)

    if username and password:
        token = await _api_login(client, username, password, warnings)
        if token:
            return SmmSession(headers={'Cookie': f'SMM_auth_token={token}'},
                              warnings=warnings, token=token)
    else:
        msg = '未配置 SMM_COOKIE/SMM_USERNAME，请在环境变量中提供 SMM 账号凭据'
        log.warning('[smm-auth] %s', msg)
        warnings.append(msg)
    return SmmSession(headers={}, warnings=warnings)


# ---------------------------------------------------------------- 取数

def _build_param(metric: dict, start: date_cls, end: date_cls) -> str:
    """构造请求 param 明文：quota_ids=<逐对象 quote 后逗号连接>&start_date=&end_date="""
    obj = {
        'data_type': 0,
        'quota_id': metric['quota_id'],
        'quota_name': metric.get('quota_name', ''),
        'quota_name_en': metric.get('quota_name_en', ''),
        'precision': metric.get('precision', 2),
        'refer_info': metric.get('refer_info', ''),
    }
    encoded = quote(json.dumps(obj, separators=(',', ':'), ensure_ascii=False), safe='')
    return f'quota_ids={encoded}&start_date={start.isoformat()}&end_date={end.isoformat()}'


def _aggregate(points: list, period: str) -> list:
    """日度点 → 周/月均价（按自然周/自然月分桶取算术平均，日期取桶内最后一天）"""
    buckets: dict = {}
    for date_str, value in points:
        try:
            dt = datetime.strptime(str(date_str)[:10], '%Y-%m-%d').date()
        except ValueError:
            continue
        if period == 'weekly':
            iso = dt.isocalendar()
            key = (iso[0], iso[1])
        else:
            key = (dt.year, dt.month)
        buckets.setdefault(key, []).append((dt, value))
    out = [(max(v)[0].isoformat(), round(sum(x[1] for x in v) / len(v), 2))
           for v in buckets.values()]
    out.sort()
    return out


async def fetch_series(client: httpx.AsyncClient, session: SmmSession,
                       metric: dict, target: date_cls) -> tuple:
    """取单个配额的时间序列 → (sorted[(date, value)], title 元信息)。

    HTTP/业务码异常统一抛 SmmLoginError（登录墙影响全部指标，调用方应终止本轮）。
    """
    quota_id = metric.get('quota_id', '')
    if not quota_id:
        raise SmmLoginError(f'指标 {metric["name"]} 未配置 quota_id（SMM 检索未命中，需人工确认）')
    if not session.token:
        raise SmmLoginError('SMM 会话缺少 JWT token（数据接口鉴权必需），'
                            '请配置 SMM_USERNAME/SMM_PASSWORD 或含 SMM_auth_token 的 SMM_COOKIE')

    lookback = metric.get('lookback_days') or DEFAULT_LOOKBACK_DAYS[metric['period']]
    end = target
    start = end - timedelta(days=lookback)
    param_hex = _encrypt_param(_build_param(metric, start, end))
    headers = {**session.headers,
               'User-Agent': SMM_UA,
               'Content-Type': 'application/x-www-form-urlencoded',
               'Accept': '*/*',
               'Referer': 'https://data-pro.smm.cn/'}

    log.info('[smm-%s] POST %s quota_id=%s 区间 %s~%s', metric['name'], SMM_DATA_URL,
             quota_id, start, end)
    resp = await client.post(SMM_DATA_URL, params={'token': session.token},
                             content=f'param={param_hex}', headers=headers)
    _log_http(resp, sent_data={'param': _mask(param_hex), 'token': _mask(session.token)})
    resp.raise_for_status()

    body = resp.text.strip()
    if not body or not all(c in '0123456789abcdefABCDEF' for c in body):
        raise SmmLoginError(f'SMM 取数响应非 hex 密文（疑似登录态失效）：{body[:200]}')
    parsed = parse_complex(_decrypt_body(body))

    code = parsed['code']
    if code not in (0, None):
        desc = _BUSINESS_CODE.get(code, '')
        raise SmmLoginError(f'SMM 取数业务失败 code={code} {desc} msg={parsed["msg"]}'
                            '（10066=访问设备已超限制，需账号持有人在 SMM 个人中心解绑设备）')
    entry = parsed['series'].get(quota_id) or {}
    points = sorted(entry.get('points', []))
    return points, entry.get('title', {})


async def fetch_metric(client: httpx.AsyncClient, session: SmmSession,
                       metric_code: str, metric: dict, target: date_cls) -> list:
    """采集单指标 → QuoteEntry 列表（区间内全部数据点，供前端画趋势）。

    aggregate 指标（SMM 仅日度）在采集侧聚合为周/月均价；无数据返回空列表。
    """
    points, title = await fetch_series(client, session, metric, target)
    if metric.get('aggregate') and points:
        points = _aggregate(points, metric['aggregate'])
    unit = title.get('unit') or metric['unit']  # 优先用 SMM 返回口径单位
    name = metric['name']
    return [QuoteEntry(metric=metric_code, metric_name=name, period=metric['period'],
                       data_date=date_str, value=value, unit=unit, region='', subject='',
                       raw={'quota_id': metric['quota_id'], 'smm_name': title.get('quota_name', ''),
                            'frequency': title.get('frequency', '')})
            for date_str, value in points]
