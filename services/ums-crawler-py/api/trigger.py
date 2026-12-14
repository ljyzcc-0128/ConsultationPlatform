"""XXL-JOB 回调触发接口（手册第十节：POST /internal/trigger/{source_code}，
保持全平台只有一套调度系统，不在 Python 侧引入独立调度器）"""
import logging
from datetime import datetime

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

from core import login_state, monitor, waf
from parsing.date_parser import parse_range_bound
from runner import run_source
from settings import SELECTORS_DIR
from supplychain.service import (check_credentials, parse_trade_date, run_gfex_collection,
                                 run_sci99_collection, run_smm_collection)

logging.basicConfig(level=logging.INFO,
                    format='%(asctime)s %(levelname)s %(name)s %(message)s')

# 挂载 ERROR 日志告警到 root logger（UMS_ALERT_ENABLED=true 时生效；异步、限流、去重）
from core.alert import install  # noqa: E402  （需在 basicConfig 之后）

install()

app = FastAPI(title='ums-crawler', version='1.0.0')


class TriggerBody(BaseModel):
    since: str | None = None   # 增量起始时间（ISO 8601），可空
    until: str | None = None   # 增量结束时间（ISO 8601），可空
    limit: int | None = None   # 限制条数（联调用），可空
    max_pages: int | None = None  # 最大翻页页数（区间抓取可调），可空


class SupplyChainTriggerBody(BaseModel):
    trade_date: str | None = None     # 交易日 yyyy-MM-dd / yyyyMMdd，缺省=今天（非交易日自动回溯）
    varieties: list[str] | None = None  # 品种代码，缺省=配置全部（lc,si,ps）；SMM 侧=指标编码清单
    period: str | None = None         # SMM 指标更新周期过滤：daily/weekly/monthly，缺省=全部指标
    trigger_type: str | None = None   # SCHEDULED/MANUAL，缺省 MANUAL


@app.get('/healthz')
async def healthz():
    return {'status': 'healthy', 'service': 'ums-crawler'}


@app.get('/internal/waf-plan')
async def waf_plan():
    """WAF 分级对抗策略 + 登录态登记（只读）：汇总选择器目录审计与凭据可用性，
    供运维/合规核对与 Java 侧展示；不触发任何抓取、不发起登录、不回显任何凭据值。"""
    return {
        'waf': waf.audit(SELECTORS_DIR),
        'login_state': login_state.check_credentials(),
        'restricted_sources': login_state.restricted_sources(),
    }


@app.get('/internal/health/dashboard')
async def health_dashboard():
    """采集健康看板（只读）：每源最近运行状态与总体统计；不触发抓取。"""
    return monitor.dashboard()


@app.get('/internal/retry/plan')
async def retry_plan():
    """次日重试清单（只读）：列出失败/疑似异常的源及其触发端点，供 Java/XXL-JOB 次日重跑。"""
    return monitor.retry_plan()


@app.post('/internal/health/credential')
async def health_credential():
    """信源登录态巡检：卓创 / S&P 会话有效期 + SMM 轻量登录探测，临期或失效即发钉钉告警。

    建议由 Java 侧定时任务（XXL-JOB）定期调用，实现「主动临期预警」，
    与采集失败时的「被动失效即报」互补。
    """
    return await check_credentials()


@app.post('/internal/trigger/{source_code}')
async def trigger(source_code: str, body: TriggerBody | None = None):
    """资讯信源采集：抓取完成后整体 POST Java /internal/ingest 入库（原 MQ 通道已移除）"""
    body = body or TriggerBody()
    since = parse_range_bound(body.since)
    until = parse_range_bound(body.until)
    try:
        summary = await run_source(source_code, since=since, until=until,
                                   limit=body.limit, max_pages=body.max_pages)
    except FileNotFoundError as exc:
        # 错误码风格对齐技术设计文档第五节（SRC 模块）
        raise HTTPException(status_code=404, detail={'code': 'SRC_4041', 'message': str(exc)})
    except ValueError as exc:
        raise HTTPException(status_code=422, detail={'code': 'SRC_4221', 'message': str(exc)})
    return summary


@app.post('/internal/trigger/supplychain/gfex')
async def trigger_gfex(body: SupplyChainTriggerBody | None = None):
    """广期所仓单采集：采集完 HTTP 推送 Java /internal/ingest，数据由 Java 加工落库"""
    body = body or SupplyChainTriggerBody()
    try:
        trade_date = parse_trade_date(body.trade_date)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail={'code': 'SC_4221', 'message': str(exc)})
    return await run_gfex_collection(trade_date=trade_date,
                                     varieties=body.varieties,
                                     trigger_type=body.trigger_type or 'MANUAL')


@app.post('/internal/trigger/supplychain/smm')
async def trigger_smm(body: SupplyChainTriggerBody | None = None):
    """SMM 报价采集（cookie/账号登录后抓取）：采集完 HTTP 推送 Java，数据由 Java 加工落库"""
    body = body or SupplyChainTriggerBody()
    try:
        trade_date = parse_trade_date(body.trade_date)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail={'code': 'SC_4221', 'message': str(exc)})
    return await run_smm_collection(trade_date=trade_date,
                                    metrics=body.varieties,
                                    period=body.period,
                                    trigger_type=body.trigger_type or 'MANUAL')


@app.post('/internal/trigger/supplychain/sci99')
async def trigger_sci99(body: SupplyChainTriggerBody | None = None):
    """卓创氮气早间提示采集（cookie 注入后抓取）：采集完 HTTP 推送 Java，数据由 Java 加工落库"""
    body = body or SupplyChainTriggerBody()
    try:
        trade_date = parse_trade_date(body.trade_date)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail={'code': 'SC_4221', 'message': str(exc)})
    return await run_sci99_collection(trade_date=trade_date,
                                      trigger_type=body.trigger_type or 'MANUAL')
