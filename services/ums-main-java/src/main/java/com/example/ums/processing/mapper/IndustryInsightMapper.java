package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpIndustryInsight;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * cp_industry_insight Mapper：CRUD 走 BaseMapper，
 * 聚合统计（分析中心情报总览 dashboard）用注解 SQL。
 * 展示口径：排除 NO_PUBLISH（归档行）与 gen_status != SUCCESS（失败行）。
 */
@Mapper
public interface IndustryInsightMapper extends BaseMapper<CpIndustryInsight> {

    String VISIBLE = "publish_status != 'NO_PUBLISH' AND gen_status = 'SUCCESS'";

    /** 重要度分布（P1/P2/P3） */
    @Select("SELECT importance AS k, COUNT(*) AS c FROM cp_industry_insight "
            + "WHERE " + VISIBLE + " GROUP BY importance")
    List<Map<String, Object>> countByImportance();

    /** 政策状态分布 */
    @Select("SELECT policy_status AS k, COUNT(*) AS c FROM cp_industry_insight "
            + "WHERE " + VISIBLE + " GROUP BY policy_status")
    List<Map<String, Object>> countByPolicyStatus();

    /** 一级分类分布 */
    @Select("SELECT category AS k, COUNT(*) AS c FROM cp_industry_insight "
            + "WHERE " + VISIBLE + " GROUP BY category")
    List<Map<String, Object>> countByCategory();

    /** 区域分布 */
    @Select("SELECT region AS k, COUNT(*) AS c FROM cp_industry_insight "
            + "WHERE " + VISIBLE + " GROUP BY region")
    List<Map<String, Object>> countByRegion();

    /** 发布状态分布 */
    @Select("SELECT publish_status AS k, COUNT(*) AS c FROM cp_industry_insight "
            + "WHERE gen_status = 'SUCCESS' GROUP BY publish_status")
    List<Map<String, Object>> countByPublishStatus();

    /** 近 12 月按事件月分布（event_date 为空按 publication_date 兜底） */
    @Select("SELECT DATE_FORMAT(COALESCE(event_date, publication_date), '%Y-%m') AS m, COUNT(*) AS c "
            + "FROM cp_industry_insight WHERE " + VISIBLE
            + " AND COALESCE(event_date, publication_date) >= DATE_SUB(CURDATE(), INTERVAL 12 MONTH) "
            + "GROUP BY m ORDER BY m")
    List<Map<String, Object>> countByMonth();

    /** 覆盖国家数（非空去重） */
    @Select("SELECT COUNT(DISTINCT country) FROM cp_industry_insight WHERE " + VISIBLE + " AND country IS NOT NULL")
    int countDistinctCountries();
}
