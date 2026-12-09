package com.example.ums.content.dto;

import java.util.List;

/**
 * 竞品页聚合数据（GET /api/v1/analysis/competitor/overview）。
 *
 * <p>一次返回竞品页全部图块数据：竞对卡 / 分细分市场统计（份额+出货）/
 * 产品对标表 / 竞对动态（供竞对卡最新动态要点使用），前端免多次请求。
 */
public record CompetitorOverviewDto(
        /** 统计年度（当前取最新有数据的年度，演示为 2026） */
        int statYear,
        /** 核心竞对情报卡 */
        List<CompetitorCard> competitors,
        /** 分细分市场统计数据（大储/工商储/户储；无数据的细分不返回） */
        List<SegmentMarket> markets,
        /** 产品与技术对标 */
        List<ProductItem> products,
        /** 竞对动态（P1 优先、日期倒序；仅竞对卡最新动态要点使用，页面不再有独立列表） */
        List<EventItem> events,
        /** AI 竞争格局研判（competitor_landscape 卡片；未生成时为 null，前端回退静态文案） */
        AnalysisInsightDto landscape) {

    /** 分细分市场统计（竞品页「竞争格局概览」细分 Tab 图表数据） */
    public record SegmentMarket(
            /** 细分名（大储/工商储/户储，与前端 Tab 值一致） */
            String segment,
            /** 该细分装机合计（GWh，合计行） */
            double totalInstallGwh,
            /** 市场份额（饼图，不含"全球合计"行） */
            List<ShareItem> shares,
            /** 出货量与同比（柱线图，不含"全球合计"行） */
            List<ShipmentItem> shipments) {
    }

    /** 核心竞对情报卡（本期跟踪条数 / 重点动态数 / 最新动态摘要） */
    public record CompetitorCard(
            long id,
            String name,
            String logoUrl,
            /** 覆盖细分市场（JSON 数组解析后） */
            List<String> segments,
            /** 本期跟踪动态条数 */
            long trackCount,
            /** 重点动态数（P1） */
            long keyEventCount,
            /** 最新动态标题（摘要展示） */
            String latestEventTitle,
            /** 最新动态日期 */
            String latestEventDate) {
    }

    /** 市场份额条目（饼图 + 份额列表） */
    public record ShareItem(
            String companyName,
            double marketSharePct,
            boolean isDemo) {
    }

    /** 出货量条目（柱图 + 同比折线） */
    public record ShipmentItem(
            String companyName,
            double shipmentGwh,
            Double yoyPct,
            boolean isDemo) {
    }

    /** 产品对标条目（表格行） */
    public record ProductItem(
            String companyName,
            String productName,
            /** 产品类型（产品形态：集装箱系统/一体柜等），与细分市场正交 */
            String productType,
            String segment,
            Double capacityValue,
            String capacityUnit,
            Double efficiencyPct,
            /** 报价单价（元/Wh，仅资讯明确提及单价时抽取，未提及为 null） */
            Double pricePerWh,
            /** 价格口径说明（直流侧/交流侧、系统集成/电芯、含税等） */
            String priceNote,
            String techRoute,
            String safetyPlan,
            String sellingPoint,
            /** 解决痛点（产品对标·深化对标内容） */
            String painPoint,
            /** 整体解决方案（系统级方案/交付模式/集成范围等，V29 深挖自资讯正文） */
            String overallSolution,
            /** 价值定位（目标市场/客户群与差异化价值主张，V29） */
            String valuePositioning,
            boolean isDemo) {
    }

    /** 竞对动态条目（竞对卡最新动态要点） */
    public record EventItem(
            long id,
            String companyName,
            String eventType,
            /** AI 抽取六类原类目（签约/订单/出货/新品/扩产/中标），演示数据为 null */
            String eventCategory,
            /** AI 细分归类（大储/工商储/户储），演示数据为 null */
            String segment,
            /** 事件区域（AI 抽取，演示数据为 null） */
            String region,
            String title,
            String summary,
            String importance,
            String eventDate,
            boolean isDemo,
            /** 关联资讯原文 id（AI 抽取数据溯源，演示数据为 null） */
            String newsId) {
    }
}
