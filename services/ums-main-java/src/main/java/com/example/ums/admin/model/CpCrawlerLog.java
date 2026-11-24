package com.example.ums.admin.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 爬虫任务日志（cp_crawler_log）：一次采集触发一行，errors 记录失败原因。 */
@TableName("cp_crawler_log")
public class CpCrawlerLog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String taskId;

    private String sourceCode;

    private String sourceName;

    private String triggerType;

    private String status;

    private Integer fetched;

    private Integer published;

    private Integer failed;

    /** 失败明细 JSON 数组字符串（[{stage, error}]） */
    private String errors;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTaskId() { return taskId; }
    public void setTaskId(String taskId) { this.taskId = taskId; }
    public String getSourceCode() { return sourceCode; }
    public void setSourceCode(String sourceCode) { this.sourceCode = sourceCode; }
    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }
    public String getTriggerType() { return triggerType; }
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getFetched() { return fetched; }
    public void setFetched(Integer fetched) { this.fetched = fetched; }
    public Integer getPublished() { return published; }
    public void setPublished(Integer published) { this.published = published; }
    public Integer getFailed() { return failed; }
    public void setFailed(Integer failed) { this.failed = failed; }
    public String getErrors() { return errors; }
    public void setErrors(String errors) { this.errors = errors; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
