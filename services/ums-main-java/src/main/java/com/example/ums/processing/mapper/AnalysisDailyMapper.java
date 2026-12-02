package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpAnalysisDaily;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 分析中心维度每日 AI 综述（cp_analysis_daily）。
 * stat_date + dimension 唯一键：upsert 收敛同日重跑 / 手动 force 重生成。
 */
@Mapper
public interface AnalysisDailyMapper extends BaseMapper<CpAnalysisDaily> {

    /** 按统计日 + 维度查综述行（dimensionDetail 组装用） */
    @Select("SELECT * FROM cp_analysis_daily WHERE stat_date = #{statDate} AND dimension = #{dimension}")
    CpAnalysisDaily selectByDateDimension(@Param("statDate") java.time.LocalDate statDate,
                                          @Param("dimension") String dimension);

    /** 幂等 upsert：同 (stat_date, dimension) 覆盖更新（任务重跑 / 手动 force 收敛点） */
    @Insert("""
            INSERT INTO cp_analysis_daily
              (stat_date, dimension, summary, judgment, key_insights, focus_items, actions,
               news_count, source_digest, status, ai_model, error_summary, generated_at)
            VALUES (#{statDate}, #{dimension}, #{summary}, #{judgment}, #{keyInsights},
                    #{focusItems}, #{actions}, #{newsCount}, #{sourceDigest}, #{status},
                    #{aiModel}, #{errorSummary}, #{generatedAt})
            ON DUPLICATE KEY UPDATE
              summary = VALUES(summary), judgment = VALUES(judgment),
              key_insights = VALUES(key_insights), focus_items = VALUES(focus_items),
              actions = VALUES(actions), news_count = VALUES(news_count),
              source_digest = VALUES(source_digest), status = VALUES(status),
              ai_model = VALUES(ai_model), error_summary = VALUES(error_summary),
              generated_at = VALUES(generated_at)
            """)
    int upsert(CpAnalysisDaily row);
}
