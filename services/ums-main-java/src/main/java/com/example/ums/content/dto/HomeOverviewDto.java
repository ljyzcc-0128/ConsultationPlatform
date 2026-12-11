package com.example.ums.content.dto;

import java.util.List;

/**
 * 分析中心·首页聚合数据（GET /api/v1/analysis/home/overview）。
 *
 * <p>一次返回首页全部图块数据：KPI 行 / AI 产业态势研判 / 供应链锂价图 /
 * 机构预测表现 / 政策关键变化 / 核心竞对异动 / 增长信号 / 重点项目机会。
 * 真实口径（竞对计数、政策计数、AI 综述、政策变化、竞对异动、市场规模、项目机会）
 * 统一来自每日信源爬取的真实数据，无数据区块返回空；isDemo 为兼容字段，恒为 false。
 */
public record HomeOverviewDto(
        /** 数据生成时间（ISO 字符串，取 AI 综述生成时间与接口当前时间的较新者口径展示） */
        String generatedAt,
        /** KPI 行（5 张卡） */
        Kpis kpis,
        /** 产业态势研判（复用 cp_analysis_daily 最新每日综述） */
        Outlook outlook,
        /** 供应链动态·碳酸锂价格（历史 + 机构预测） */
        Lithium lithium,
        /** 机构预测表现表 */
        List<ForecastAccuracyItem> forecastAccuracy,
        /** 政策与合规·关键变化（cp_industry_insight 政策与监管类） */
        List<InsightItem> policyChanges,
        /** 供应链 AI 观点与影响（cp_industry_insight 竞争格局与供应链类，锂价区展示） */
        List<InsightItem> supplyChainViews,
        /** 行业与竞品·核心竞对异动（P1 动态） */
        List<CompetitorMoveItem> competitorMoves,
        /** 市场规模·关键增长信号（迷你趋势卡） */
        List<GrowthSignal> growthSignals,
        /** 项目与机会·最新重点机会表 */
        List<ProjectItem> projects) {

    /** KPI 行：五张卡（全部真实统计；isDemo 为兼容字段，恒为 false） */
    public record Kpis(
            EventKpi competitorEvents,
            CountKpi policyUpdates,
            MarketKpi marketSize,
            CountKpi projects,
            PriceKpi lithiumPrice) {

        /** 重要竞对动态（近 30 天）：总数 + P1 重点数（真实统计） */
        public record EventKpi(long count, long p1Count, boolean isDemo) {
        }

        /** 计数型 KPI（政策更新 / 项目机会数，项目带同比） */
        public record CountKpi(long count, Double yoyPct, boolean isDemo) {
        }

        /** 市场规模 KPI（cp_market_metric 真实值 + 同比；无数据 value/yoyPct 为 null） */
        public record MarketKpi(Double value, String unit, Double yoyPct, boolean isDemo) {
        }

        /** 碳酸锂均价 KPI（最新值 + 周环比/月环比，服务层计算） */
        public record PriceKpi(Double value, String unit, Double wowPct, Double momPct, boolean isDemo) {
        }
    }

    /** 产业态势研判：cp_analysis_daily 最新每日综述（真实 AI 管道） */
    public record Outlook(
            String statDate,
            String dimension,
            String summary,
            /** 态势判断（方向性结论，前端提取方向词做标签展示） */
            String judgment,
            /** 关键洞察（JSON 数组解析后，可为空） */
            List<String> keyInsights,
            String generatedAt) {
    }

    /** 碳酸锂价格：历史线 + 机构预测虚线（预测区间阴影由前端按多机构值计算） */
    public record Lithium(
            String unit,
            List<PricePoint> history,
            List<ForecastSeries> forecasts) {

        /** 价格点（日期 + 值） */
        public record PricePoint(String date, double value) {
        }

        /** 单机构预测序列 */
        public record ForecastSeries(String org, List<PricePoint> points) {
        }
    }

    /** 机构预测表现表行（近 12 个月，30 日价格涨跌方向预测） */
    public record ForecastAccuracyItem(
            String orgName,
            /** 最新观点：看涨/看跌 */
            String stance,
            int correctCount,
            int wrongCount,
            /** 历史准确率（%） */
            Double accuracyPct,
            String evalPeriod,
            boolean isDemo) {
    }

    /** 政策关键变化条目（cp_industry_insight，真实数据） */
    public record InsightItem(
            String insightId,
            String title,
            String summary,
            String region,
            String eventDate,
            String importance) {
    }

    /** 核心竞对异动条目（cp_competitor_event P1） */
    public record CompetitorMoveItem(
            long id,
            String companyName,
            String eventType,
            String title,
            /** 动态摘要（列表行展示，缺省回退标题） */
            String summary,
            String importance,
            String eventDate,
            boolean isDemo) {
    }

    /** 关键增长信号迷你卡（最新同比增速 + 近 12 期趋势；暂无真实采集通道，恒为空列表） */
    public record GrowthSignal(
            String code,
            String name,
            Double latestPct,
            List<GrowthPoint> points) {

        /** 增长趋势点 */
        public record GrowthPoint(String date, double pct) {
        }
    }

    /** 重点机会表行 */
    public record ProjectItem(
            String projectName,
            String country,
            String scenario,
            Double capacityMwh,
            String stage,
            long attention,
            String eventDate,
            boolean isDemo) {
    }
}
