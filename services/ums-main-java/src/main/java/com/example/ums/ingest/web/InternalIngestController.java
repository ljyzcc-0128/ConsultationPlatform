package com.example.ums.ingest.web;

import com.example.ums.admin.mapper.AdminSourceMapper;
import com.example.ums.admin.mapper.CrawlerLogMapper;
import com.example.ums.admin.model.CpCrawlerLog;
import com.example.ums.admin.model.CpSource;
import com.example.ums.ai.async.AiEnrichExecutor;
import com.example.ums.common.alert.AlertService;
import com.example.ums.content.service.CompetitorEventTrigger;
import com.example.ums.content.service.MarketMetricIngestService;
import com.example.ums.ingest.model.CrawlerPayload;
import com.example.ums.processing.model.MarketMetricMessage;
import com.example.ums.processing.model.RawItemFetchedMessage;
import com.example.ums.processing.service.NewsIngestService;
import com.example.ums.supplychain.model.GfexWbillMessage;
import com.example.ums.supplychain.model.QuoteMessage;
import com.example.ums.supplychain.service.SupplyChainIngestService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 爬虫采集结果接收接口（放弃 MQ 后的统一入库入口，与 /internal/trigger 同级，
 * 一期内网信任不鉴权）。爬虫一次采集推送一条：资讯逐条入库 + AI 异步加工；
 * 供应链转 SupplyChainIngestService 加工落库。所有任务均落 cp_crawler_log，
 * 失败信源与原因可在管理后台「爬虫日志」页排查（替代原死信队列管理）。
 *
 * 失败语义：资讯单条失败计入日志不中断（入库幂等可重推）；供应链全部数据点加工失败
 * → 5xx，爬虫重试 3 次后放弃（数据由下次定时采集回补）。
 */
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalIngestController {

    private static final Logger log = LoggerFactory.getLogger(InternalIngestController.class);

    private final NewsIngestService newsIngestService;
    private final SupplyChainIngestService supplyChainIngestService;
    private final MarketMetricIngestService marketMetricIngestService;
    private final AiEnrichExecutor aiEnrichExecutor;
    private final CompetitorEventTrigger competitorEventTrigger;
    private final AdminSourceMapper adminSourceMapper;
    private final CrawlerLogMapper crawlerLogMapper;
    private final ObjectMapper objectMapper;
    private final AlertService alertService;

    @PostMapping("/ingest")
    public ResponseEntity<Map<String, Object>> ingest(@RequestBody CrawlerPayload payload) {
        if (payload.kind() == null || payload.task_id() == null || payload.task_id().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少 kind / task_id"));
        }
        List<String> errors = normalizeErrors(payload.errors());

        int ingested;
        try {
            ingested = switch (payload.kind()) {
                case CrawlerPayload.KIND_NEWS -> ingestNews(payload, errors);
                case CrawlerPayload.KIND_WBILL -> ingestWbill(payload, errors);
                case CrawlerPayload.KIND_SMM -> ingestQuote(payload, errors, true);
                case CrawlerPayload.KIND_SCI99 -> ingestQuote(payload, errors, false);
                case CrawlerPayload.KIND_MARKET_METRIC -> ingestMarketMetric(payload, errors);
                default -> throw new IllegalArgumentException("未知 kind: " + payload.kind());
            };
        } catch (Exception e) {
            errors.add("ingest: " + e.getMessage());
            recordLog(payload, 0, errors);
            log.warn("[ingest] 采集结果加工失败 kind={} task_id={}: {}",
                    payload.kind(), payload.task_id(), e.getMessage());
            // 5xx 触发爬虫重试（重推幂等：入库均按唯一键 upsert）
            return ResponseEntity.internalServerError().body(Map.of(
                    "error", e.getMessage(), "taskId", payload.task_id()));
        }

        recordLog(payload, ingested, errors);
        return ResponseEntity.ok(Map.of(
                "taskId", payload.task_id(),
                "ingested", ingested,
                "failed", errors.size()));
    }

    /** 资讯逐条入库（单条失败计错误不中断），入库成功即触发 AI 异步加工。 */
    private int ingestNews(CrawlerPayload payload, List<String> errors) {
        int saved = 0;
        List<Map<String, Object>> items = payload.items() == null ? List.of() : payload.items();
        for (Map<String, Object> item : items) {
            try {
                RawItemFetchedMessage.Item parsed = objectMapper.convertValue(
                        item, RawItemFetchedMessage.Item.class);
                RawItemFetchedMessage message = new RawItemFetchedMessage(
                        payload.schema_version() == null ? "1.0" : payload.schema_version(),
                        payload.event() == null ? "raw.item.fetched" : payload.event(),
                        payload.task_id(), payload.fetched_at(), parsed);
                String articleId = newsIngestService.ingest(message);
                aiEnrichExecutor.enrichAsync(articleId);
                saved++;
            } catch (Exception e) {
                String title = String.valueOf(item.getOrDefault("title", item.get("original_url")));
                errors.add(title + ": " + e.getMessage());
                log.warn("[ingest] 资讯入库失败 task_id={} title={}: {}",
                        payload.task_id(), title, e.getMessage());
            }
        }
        if (saved > 0) {
            // 采集批次入库成功 → 事件驱动竞对事件抽取（按 news_id 幂等，重复触发零 token）
            // 综述不在此触发：AI 分析未完成时必然空转；改由 analysis-written（逐篇分析落库）防抖驱动
            try {
                competitorEventTrigger.triggerAfterChange("batch-ingested");
            } catch (Exception e) {
                log.warn("[ingest] 触发竞对事件抽取失败 task_id={}: {}", payload.task_id(), e.getMessage());
            }
        }
        return saved;
    }

    /** 供应链仓单加工（全部品种失败抛异常 → 5xx 重推）。 */
    private int ingestWbill(CrawlerPayload payload, List<String> errors) {
        GfexWbillMessage message = objectMapper.convertValue(toMessageMap(payload), GfexWbillMessage.class);
        return supplyChainIngestService.ingest(message);
    }

    /** 供应链报价加工（SMM/卓创共用契约）。 */
    private int ingestQuote(CrawlerPayload payload, List<String> errors, boolean smm) {
        QuoteMessage message = objectMapper.convertValue(toMessageMap(payload), QuoteMessage.class);
        return smm ? supplyChainIngestService.ingestSmm(message)
                : supplyChainIngestService.ingestSci99(message);
    }

    /** 分析中心市场指标加工（落 cp_market_metric；全部条目失败抛异常 → 5xx 重推）。 */
    private int ingestMarketMetric(CrawlerPayload payload, List<String> errors) {
        MarketMetricMessage message = objectMapper.convertValue(toMessageMap(payload), MarketMetricMessage.class);
        return marketMetricIngestService.ingest(message);
    }

    /** payload → 原 MQ 消息契约 Map（errors 拍平为字符串列表，对齐既有 record 定义）。 */
    private Map<String, Object> toMessageMap(CrawlerPayload payload) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("schema_version", payload.schema_version());
        map.put("event", payload.event());
        map.put("task_id", payload.task_id());
        map.put("fetched_at", payload.fetched_at());
        map.put("source_name", payload.source_name());
        map.put("trigger_type", payload.trigger_type());
        map.put("started_at", payload.started_at());
        map.put("finished_at", payload.finished_at());
        map.put("fetched", payload.fetched());
        map.put("failed", payload.failed());
        map.put("errors", normalizeErrors(payload.errors()));
        map.put("entries", payload.entries());
        map.put("commentary", payload.commentary());
        return map;
    }

    /** 爬虫错误明细 [{variety|metric|url|stage, error}] → ["stage: error"]，单条 500 字截断。 */
    private List<String> normalizeErrors(List<Map<String, Object>> raw) {
        List<String> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        for (Map<String, Object> e : raw) {
            String stage = String.valueOf(e.getOrDefault("variety",
                    e.getOrDefault("metric", e.getOrDefault("url",
                            e.getOrDefault("stage", "crawl")))));
            String error = String.valueOf(e.getOrDefault("error", e));
            if (error.length() > 500) {
                error = error.substring(0, 500);
            }
            list.add(stage + ": " + error);
            if (list.size() >= 50) {
                list.add("...（错误明细超过 50 条已截断）");
                break;
            }
        }
        return list;
    }

    /** 落爬虫任务日志（cp_crawler_log，一行/次触发）；日志写失败不影响主流程。 */
    private void recordLog(CrawlerPayload payload, int ingested, List<String> errors) {
        try {
            CpCrawlerLog row = new CpCrawlerLog();
            row.setTaskId(payload.task_id());
            row.setSourceCode(payload.source_code() == null ? payload.kind() : payload.source_code());
            row.setSourceName(payload.source_name());
            row.setTriggerType(payload.trigger_type() == null ? "MANUAL" : payload.trigger_type());
            row.setFetched(payload.fetched() == null ? 0 : payload.fetched());
            row.setPublished(ingested);
            row.setFailed(errors.size());
            String status;
            if (errors.isEmpty()) {
                status = "SUCCESS";
            } else if (ingested > 0) {
                status = "PARTIAL";
            } else {
                status = "FAILED";
            }
            row.setStatus(status);
            try {
                row.setErrors(objectMapper.writeValueAsString(errors));
            } catch (Exception ignored) {
                row.setErrors("[]");
            }
            row.setStartedAt(parseUtc(payload.started_at()));
            row.setFinishedAt(parseUtc(payload.finished_at()));
            crawlerLogMapper.insert(row);
            // 资讯信源：本轮零入库且报错（FAILED）→ 按信源粒度上报；连续两轮失败（默认门槛 2）才真正告警
            if ("FAILED".equals(status) && CrawlerPayload.KIND_NEWS.equals(payload.kind())) {
                String code = payload.source_code();
                alertService.alertSourceFailure(code, resolveSourceName(code, payload.source_name()),
                        errors.isEmpty() ? "抓取失败（零入库）" : errors.get(0));
            }
        } catch (Exception e) {
            log.warn("[ingest] 爬虫日志落库失败 task_id={}: {}", payload.task_id(), e.getMessage());
        }
    }

    /** 信源显示名：优先 payload 自带名称，缺失则按 source_id 查 cp_source，仍缺失回退占位名。
     * 保证告警标题始终同时带「名称 + 信源 id」，便于第一时间定位处理。 */
    private String resolveSourceName(String sourceCode, String payloadName) {
        if (payloadName != null && !payloadName.isBlank()) {
            return payloadName;
        }
        if (sourceCode != null && !sourceCode.isBlank()) {
            try {
                CpSource source = adminSourceMapper.selectById(sourceCode);
                if (source != null && source.getSourceName() != null && !source.getSourceName().isBlank()) {
                    return source.getSourceName();
                }
            } catch (Exception e) {
                log.warn("[ingest] 查询信源名称失败 source_id={}: {}", sourceCode, e.getMessage());
            }
        }
        return "未知名称";
    }

    /** UTC ISO 8601 → LocalDateTime(UTC)；解析失败回退当前时间（与供应链 ingest 口径一致）。 */
    private static LocalDateTime parseUtc(String iso) {
        if (iso != null && !iso.isBlank()) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(iso), ZoneOffset.UTC);
            } catch (Exception ignored) {
                // 兜底：时间非法不阻断日志落库
            }
        }
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
