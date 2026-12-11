package com.example.ums.content.dto;

import java.util.List;

/**
 * 市场规模与趋势页聚合数据（GET /api/v1/analysis/market/overview，登录即可访问）。
 *
 * <p>口径：除装机趋势序列外均来自信源事件聚合（cp_competitor_event，is_demo=0 且 review_status=PUBLISHED）。
 * 主口径为「签约/中标容量（GWh）」；区域、事件类型结构、细分结构、月度趋势均由事件容量聚合；
 * 装机趋势序列读 cp_market_metric（LLM 抽取的真实年度装机 + 预测基线）；
 * 市场结构按「事件类型 × 细分」；产品容量段读 cp_product_spec；市场观察取
 * cp_analysis_daily（市场规模与趋势维度）+ cp_industry_insight（市场规模类）。
 *
 * <p>服务端一次返回全部图块（KPI/环形/区域排行/结构/趋势/洞察/观察），前端免多次请求；
 * 无任何真实事件数据时所有列表为空，前端渲染空态。
 */
public record MarketOverviewDto(
        /** 是否含演示数据（本接口仅取 is_demo=0，恒为 false；保留字段供前端统一标注） */
        boolean isDemo,
        /** 生效的时间窗口 */
        RangeInfo range,
        /** 核心指标（本期签约/中标容量、环比、重点区域、主力细分） */
        List<Kpi> kpis,
        /** 事件类型容量占比（环形图；签约/订单/中标/出货/扩产…） */
        List<CategoryItem> categories,
        /** 区域排行（按归一后区域汇总容量，容量倒序） */
        List<RegionItem> regions,
        /** 细分容量结构（大储/工商储/户储） */
        List<SegmentItem> segments,
        /** 市场结构：事件类型 × 细分（容量矩阵） */
        List<StructureItem> structures,
        /** 产品容量段（cp_product_spec，静态规格口径） */
        List<ProductItem> products,
        /** 月度趋势（近月容量 + 事件数，按时间升序） */
        List<TrendItem> trend,
        /** 全球新增装机年度序列（cp_market_metric 真实值 + 预测基线；卡6 装机趋势，无数据为空列表） */
        List<InstalledPoint> installedTrend,
        /** 洞察要点（服务端按当期数据动态生成，前端句首加粗） */
        List<String> insights,
        /** 市场观察（每日分析 + 事件级 insight，P1 优先、日期倒序） */
        List<Observation> observations,
        /** AI 市场趋势研判（market_trend 卡片；未生成时为 null，前端回退静态文案） */
        AnalysisInsightDto analysis,
        /** AI 市场规模预测（market_forecast 卡片的预测结构；未生成时为 null） */
        AnalysisInsightDto.Forecast forecast,
        /** KPI 口径标注（market_kpi_annotation 卡片；未生成时为空列表） */
        List<AnalysisInsightDto.Annotation> kpiAnnotations) {

    /** 生效时间窗口 */
    public record RangeInfo(String code, String label, String dateFrom, String dateTo) {
    }

    /** 核心指标卡（value 为服务端预格式化文本，unit 为量纲，sub 为补充说明） */
    public record Kpi(String key, String label, String value, String unit, String sub) {
    }

    /** 事件类型容量占比条目 */
    public record CategoryItem(String category, double mwh, long cnt, double sharePct) {
    }

    /** 区域排行条目（region 为归一后区域/国家名） */
    public record RegionItem(String region, double mwh, long cnt, double sharePct) {
    }

    /** 细分容量条目 */
    public record SegmentItem(String segment, double mwh, long cnt, double sharePct) {
    }

    /** 市场结构矩阵条目（事件类型 × 细分容量，MWh；无容量或无量纲细分的组合不返回） */
    public record StructureItem(String category, String segment, double mwh) {
    }

    /** 产品容量段条目 */
    public record ProductItem(String companyName, String productName, String productType,
                              String segment, Double capacityValue, String capacityUnit) {
    }

    /** 月度趋势条目 */
    public record TrendItem(String month, double mwh, long cnt) {
    }

    /** 全球新增装机趋势条目（period 为年度 YYYY；yoyPct 同比；forecast=true 为预测基线值） */
    public record InstalledPoint(String period, double value, String unit, Double yoyPct, boolean forecast) {
    }

    /** 市场观察条目（source：daily=每日分析，insight=事件级洞察） */
    public record Observation(String source, String dimension, String title, String summary,
                              String judgment, String date, String importance) {
    }
}
