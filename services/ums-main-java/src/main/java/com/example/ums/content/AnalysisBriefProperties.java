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

    /**
     * 事件触发防抖窗口（毫秒）。AI 分析逐篇落库会触发 N 次刷新，这里做尾触发合并：
     * 静默超过该窗口才真正生成一次，避免随 articleId 集合增长而重复重算、打 N 次 LLM。
     */
    private long triggerDebounceMs = 30000;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getMaxNewsPerDimension() { return maxNewsPerDimension; }
    public void setMaxNewsPerDimension(int maxNewsPerDimension) { this.maxNewsPerDimension = maxNewsPerDimension; }
    public int getMaxInputChars() { return maxInputChars; }
    public void setMaxInputChars(int maxInputChars) { this.maxInputChars = maxInputChars; }
    public long getTriggerDebounceMs() { return triggerDebounceMs; }
    public void setTriggerDebounceMs(long triggerDebounceMs) { this.triggerDebounceMs = triggerDebounceMs; }
}
