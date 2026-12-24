package com.example.ums.content.dto;

import java.util.List;

/**
 * 竞品企业详情（GET /api/v1/analysis/competitor/{id}/detail，「查看详情」抽屉）。
 *
 * <p>一次聚合企业档案 / 区域竞品位次 / 全部已发布动态时间线 / 月度容量聚合 /
 * 产品规格 / AI 企业研判（competitor_company_{id}，未生成时为 null）。
 */
public record CompetitorDetailDto(
        /** 企业档案 */
        CompetitorProfile profile,
        /** 区域竞品位次（cp_competitor_region_brand 底档，按企业名+别名匹配） */
        List<RegionRank> regionRanks,
        /** 全部已发布动态（时间线，日期倒序；带溯源 newsId/来源） */
        List<DetailEvent> events,
        /** 月度容量聚合（签约/订单/中标/出货类，MWh，按月升序） */
        List<MonthlyCapacity> monthlyCapacity,
        /** 产品规格（cp_product_spec，按细分与容量倒序） */
        List<CompetitorOverviewDto.ProductItem> products,
        /** AI 企业研判卡（competitor_company_{id}；未生成时为 null，前端展示占位说明） */
        AnalysisInsightDto insight) {

    /** 企业档案 */
    public record CompetitorProfile(
            long id,
            String name,
            String logoUrl,
            /** 是否重点对标企业 */
            boolean isKey,
            /** 覆盖细分市场（大储/工商储/户储） */
            List<String> segments,
            /** 跟踪状态：ACTIVE（跟踪中）/PAUSED（暂停跟踪） */
            String status,
            /** 别名/简称（含 AI 自动学习项，溯源展示用） */
            List<String> aliases,
            /** 关注理由备注（后台维护） */
            String note,
            /** 数据来源名称 */
            String sourceName,
            boolean isDemo) {
    }

    /** 区域竞品位次（如 工商储 × EU 第 5 位） */
    public record RegionRank(
            /** 细分市场（工商储/大储） */
            String segment,
            /** 区域代码（NAM/AU/LATAM/MEA/APAC/EU） */
            String region,
            /** 位次（名单列顺序=当地竞争位次） */
            int rankNo,
            /** 名单标注的重点品牌 */
            boolean isKey) {
    }

    /** 企业动态明细（时间线条目，比竞品页 EventItem 多溯源/容量字段） */
    public record DetailEvent(
            long id,
            String eventType,
            /** AI 抽取六类原类目（签约/订单/出货/新品/扩产/中标） */
            String eventCategory,
            String segment,
            String region,
            /** 应用场景（独立储能/光伏配储等，无则为 null） */
            String scenario,
            String title,
            String summary,
            String importance,
            String eventDate,
            /** 事件容量（MWh，仅签约/订单/中标/出货类且有容量时非空） */
            Double capacityMwh,
            /** AI 抽取置信度（0-1，溯源展示） */
            Double confidence,
            /** 关联资讯原文 id（溯源，可跳转 /news/{newsId}） */
            String newsId,
            /** 来源信源名称 */
            String sourceName,
            boolean isDemo) {
    }

    /** 月度容量聚合条目 */
    public record MonthlyCapacity(String month, double mwh) {
    }
}
