package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpAnalysisInsight;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 分析中心卡片级 AI 分析与预测（cp_analysis_insight）。
 * card_key + stat_date 唯一键：upsert 收敛同日重跑 / 手动 force 重生成。
 */
@Mapper
public interface AnalysisInsightMapper extends BaseMapper<CpAnalysisInsight> {

    /** 最近一次成功生成的卡片（查询侧只读，零 LLM） */
    @Select("""
            SELECT * FROM cp_analysis_insight
            WHERE card_key = #{cardKey} AND status = 'SUCCESS'
            ORDER BY stat_date DESC, id DESC
            LIMIT 1
            """)
    CpAnalysisInsight selectLatest(@Param("cardKey") String cardKey);

    /** 按卡片 + 基准日查行（生成任务判缓存用） */
    @Select("SELECT * FROM cp_analysis_insight WHERE card_key = #{cardKey} AND stat_date = #{statDate}")
    CpAnalysisInsight selectByCardDate(@Param("cardKey") String cardKey,
                                       @Param("statDate") java.time.LocalDate statDate);

    /** 幂等 upsert：同 (card_key, stat_date) 覆盖更新（任务重跑 / 手动 force 收敛点） */
    @Insert("""
            INSERT INTO cp_analysis_insight
              (card_key, stat_date, headline, judgment, analysis, forecast_json,
               drivers_json, risks_json, actions_json, annotations_json, input_digest,
               ai_model, status, error_summary, generated_at)
            VALUES (#{cardKey}, #{statDate}, #{headline}, #{judgment}, #{analysis},
                    #{forecastJson}, #{driversJson}, #{risksJson}, #{actionsJson},
                    #{annotationsJson}, #{inputDigest}, #{aiModel}, #{status},
                    #{errorSummary}, #{generatedAt})
            ON DUPLICATE KEY UPDATE
              headline = VALUES(headline), judgment = VALUES(judgment), analysis = VALUES(analysis),
              forecast_json = VALUES(forecast_json), drivers_json = VALUES(drivers_json),
              risks_json = VALUES(risks_json), actions_json = VALUES(actions_json),
              annotations_json = VALUES(annotations_json), input_digest = VALUES(input_digest),
              ai_model = VALUES(ai_model), status = VALUES(status),
              error_summary = VALUES(error_summary), generated_at = VALUES(generated_at)
            """)
    int upsert(CpAnalysisInsight row);
}
