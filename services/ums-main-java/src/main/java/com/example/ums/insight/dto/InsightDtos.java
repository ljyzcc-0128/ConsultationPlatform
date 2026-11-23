package com.example.ums.insight.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 分析中心「事件情报」对外 DTO（REST 契约）。
 * JSON 结构化字段在 Service 层完成 String → 对象解析，前端直接消费。
 */
public final class InsightDtos {

    private InsightDtos() {
    }

    /** C 关键内容条目 */
    public record KeyDetailDto(String item, String detail) {
    }

    /** E 核心数据（KeyMetric） */
    public record KeyMetricDto(
            String metricName,
            String value,
            String valueMin,
            String valueMax,
            String comparator,
            String unit,
            String currency,
            String metricDefinition,
            String scope,
            String period,
            String conditions,
            String dataType,
            String formula,
            String inputFactIds,
            String assumptions,
            String verificationStatus) {
    }

    /** F BESS 影响（Implication） */
    public record ImplicationDto(
            String dimension,
            String applicationScenario,
            String analysis,
            String supportingFactIds,
            String mechanism,
            String impactDirection,
            String impactCertainty,
            String assumptions,
            String limitations) {
    }

    /** G 政策演进节点 */
    public record EvolutionDto(String date, String event) {
    }

    /** I 信息来源（Source） */
    public record SourceDto(
            String sourceId,
            String publisher,
            String title,
            String url,
            String publicationDate,
            String documentNumber,
            String language,
            String sourceType,
            String supportingFacts) {
    }

    /** 原子事实（证据追溯） */
    public record AtomicFactDto(
            String factId,
            String claim,
            String actor,
            String scope,
            String conditions,
            String factType,
            String criticality,
            String evidenceLocations,
            String verificationStatus) {
    }

    /** 情报列表行 */
    public record InsightListItemDto(
            String insightId,
            String title,
            String region,
            String country,
            String category,
            LocalDate eventDate,
            String policyStatus,
            String projectStatus,
            String relevance,
            String importance,
            String noveltyLevel,
            String publishStatus,
            String summary,
            LocalDateTime analysisAsOf) {
    }

    /** 分页结果 */
    public record InsightPageDto(
            int page,
            int size,
            long total,
            List<InsightListItemDto> items) {
    }

    /** 情报详情（A–I 模块全量） */
    public record InsightDetailDto(
            String insightId,
            String newsId,
            /**
             * 主来源资讯 ID（"查看来源资讯原文"跳转目标）。
             * 口子预留：当前单篇资讯生成一份情报，= newsId；
             * 后续事件级归并（一份情报对应多条来源资讯）时，
             * 按来源信源的 cp_source.credibility_tier（人工排级 1=最高/2=常规/3=低）取最高可信度信源的资讯。
             */
            String primarySourceNewsId,
            String title,
            String originalTitle,
            String region,
            String country,
            String market,
            String category,
            List<String> subcategories,
            LocalDate eventDate,
            LocalDate publicationDate,
            String policyStatus,
            String projectStatus,
            String relevance,
            String importance,
            String noveltyLevel,
            List<String> applicationScenarios,
            String summary,
            List<KeyDetailDto> keyDetails,
            String changes,
            List<KeyMetricDto> keyMetrics,
            List<ImplicationDto> bessImplications,
            List<EvolutionDto> policyEvolution,
            List<String> openIssues,
            List<SourceDto> sources,
            List<AtomicFactDto> atomicFacts,
            String publishStatus,
            List<String> reviewReasons,
            LocalDateTime analysisAsOf,
            String aiModel) {
    }

    /** 情报总览 dashboard（分析中心首页聚合统计） */
    public record InsightStatsDto(
            long total,
            long readyCount,
            int countryCount,
            Map<String, Long> byImportance,
            Map<String, Long> byPolicyStatus,
            Map<String, Long> byCategory,
            Map<String, Long> byRegion,
            Map<String, Long> byPublishStatus,
            List<MonthCountDto> monthly,
            List<InsightListItemDto> latest) {
    }

    public record MonthCountDto(String month, long count) {
    }
}
