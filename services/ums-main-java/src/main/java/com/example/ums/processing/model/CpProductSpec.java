package com.example.ums.processing.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * cp_product_spec 竞品产品对标实体（MyBatis-Plus 映射）。
 *
 * <p>写入路径：AI 自动抽取管道（is_demo=0，source_name="信源抽取"），
 * 由新闻明确提及的产品/技术参数抽取产品名、形态、容量、效率、技术路线等，
 * 供竞品页「产品与技术对标」展示。product_type/pain_point 为 V18/V19 增补维度。
 * created_at 由数据库 DEFAULT CURRENT_TIMESTAMP 维护，不映射。
 */
@TableName("cp_product_spec")
public class CpProductSpec {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 关联 cp_competitor.id */
    private Long competitorId;

    /** 产品名称 */
    private String productName;

    /** 产品类型（产品形态）：集装箱系统/一体柜等，与细分市场正交 */
    private String productType;

    /** 细分市场：大储/工商储/户储 */
    private String segment;

    /** 容量数值（配合 capacityUnit） */
    private BigDecimal capacityValue;

    /** 容量单位：MWh/kWh */
    private String capacityUnit;

    /** 系统效率（%） */
    private BigDecimal efficiencyPct;

    /** 报价（元/Wh），仅资讯正文明确出现单价时抽取（V28） */
    private BigDecimal pricePerWh;

    /** 价格口径说明（直流侧/交流侧、系统集成/电芯、含税等，V28） */
    private String priceNote;

    /** 技术路线（如 液冷温控/构网型） */
    private String techRoute;

    /** 安全方案 */
    private String safetyPlan;

    /** 核心卖点 */
    private String coreSellingPoint;

    /** 整体解决方案（系统级方案/交付模式/集成范围等，V29 深挖自资讯正文） */
    private String overallSolution;

    /** 价值定位（目标市场/客户群与差异化价值主张，V29） */
    private String valuePositioning;

    /** 产品图地址（null=前端不展示图片） */
    private String productImage;

    /** 产品解决的客户痛点（对标分析展示） */
    private String painPoint;

    /** 演示数据标记 1=是 */
    private Integer isDemo;

    /** 数据来源名称（溯源） */
    private String sourceName;

    /** DB 自动维护，仅查询映射用 */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getCompetitorId() { return competitorId; }
    public void setCompetitorId(Long competitorId) { this.competitorId = competitorId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getProductType() { return productType; }
    public void setProductType(String productType) { this.productType = productType; }
    public String getSegment() { return segment; }
    public void setSegment(String segment) { this.segment = segment; }
    public BigDecimal getCapacityValue() { return capacityValue; }
    public void setCapacityValue(BigDecimal capacityValue) { this.capacityValue = capacityValue; }
    public String getCapacityUnit() { return capacityUnit; }
    public void setCapacityUnit(String capacityUnit) { this.capacityUnit = capacityUnit; }
    public BigDecimal getEfficiencyPct() { return efficiencyPct; }
    public void setEfficiencyPct(BigDecimal efficiencyPct) { this.efficiencyPct = efficiencyPct; }
    public BigDecimal getPricePerWh() { return pricePerWh; }
    public void setPricePerWh(BigDecimal pricePerWh) { this.pricePerWh = pricePerWh; }
    public String getPriceNote() { return priceNote; }
    public void setPriceNote(String priceNote) { this.priceNote = priceNote; }
    public String getTechRoute() { return techRoute; }
    public void setTechRoute(String techRoute) { this.techRoute = techRoute; }
    public String getSafetyPlan() { return safetyPlan; }
    public void setSafetyPlan(String safetyPlan) { this.safetyPlan = safetyPlan; }
    public String getCoreSellingPoint() { return coreSellingPoint; }
    public void setCoreSellingPoint(String coreSellingPoint) { this.coreSellingPoint = coreSellingPoint; }
    public String getOverallSolution() { return overallSolution; }
    public void setOverallSolution(String overallSolution) { this.overallSolution = overallSolution; }
    public String getValuePositioning() { return valuePositioning; }
    public void setValuePositioning(String valuePositioning) { this.valuePositioning = valuePositioning; }
    public String getProductImage() { return productImage; }
    public void setProductImage(String productImage) { this.productImage = productImage; }
    public String getPainPoint() { return painPoint; }
    public void setPainPoint(String painPoint) { this.painPoint = painPoint; }
    public Integer getIsDemo() { return isDemo; }
    public void setIsDemo(Integer isDemo) { this.isDemo = isDemo; }
    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
