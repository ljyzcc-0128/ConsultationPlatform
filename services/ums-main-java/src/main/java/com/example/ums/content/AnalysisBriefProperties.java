package com.example.ums.content;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 分析中心维度每日 AI 综述配置（ums.analysis.brief）。
 * 依赖 ums.llm 配置；未配置 LLM 或 enabled=false 时生成任务跳过，
 * 查询接口返回 null，前端回退静态文案。
 */
@ConfigurationProperties(prefix = "ums.analysis.brief")
public class AnalysisBriefProperties {

    /** 总开关（UMS_ANALYSIS_BRIEF_ENABLED） */
    private boolean enabled = true;

    /** prompt 中每维度最多输入条数（按重要性降序截断，控制 token 成本） */
    private int maxNewsPerDimension = 20;

    /** 单维度 prompt 用户输入截断（字符） */
    private int maxInputChars = 8000;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getMaxNewsPerDimension() { return maxNewsPerDimension; }
    public void setMaxNewsPerDimension(int maxNewsPerDimension) { this.maxNewsPerDimension = maxNewsPerDimension; }
    public int getMaxInputChars() { return maxInputChars; }
    public void setMaxInputChars(int maxInputChars) { this.maxInputChars = maxInputChars; }
}
