package com.example.ums.processing.mapper;

import com.example.ums.processing.model.CpInsightDimensionBrief;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 四维度每日综述（v2.0 文档 5.2）。dimension + brief_date 唯一，
 * 重跑走「先删后插」保证覆盖更新。
 */
@Mapper
public interface InsightDimensionBriefMapper {

    @Select("SELECT * FROM cp_insight_dimension_brief WHERE dimension = #{dimension} "
            + "ORDER BY brief_date DESC LIMIT 1")
    CpInsightDimensionBrief selectLatest(@Param("dimension") String dimension);

    @Select("SELECT * FROM cp_insight_dimension_brief WHERE dimension = #{dimension} "
            + "AND brief_date = #{briefDate} LIMIT 1")
    CpInsightDimensionBrief selectByDate(@Param("dimension") String dimension,
            @Param("briefDate") java.time.LocalDate briefDate);

    @Insert("INSERT INTO cp_insight_dimension_brief "
            + "(dimension, brief_date, content, event_count, p1_count, p2_count, p3_count, "
            + "source_insights, ai_model) VALUES "
            + "(#{dimension}, #{briefDate}, #{content}, #{eventCount}, #{p1Count}, #{p2Count}, "
            + "#{p3Count}, #{sourceInsights}, #{aiModel})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(CpInsightDimensionBrief row);

    @org.apache.ibatis.annotations.Delete(
            "DELETE FROM cp_insight_dimension_brief WHERE dimension = #{dimension} AND brief_date = #{briefDate}")
    int deleteByKey(@Param("dimension") String dimension, @Param("briefDate") java.time.LocalDate briefDate);
}
