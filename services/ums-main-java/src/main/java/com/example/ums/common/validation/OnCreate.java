package com.example.ums.common.validation;

/**
 * 校验分组：新增（Create）操作必填字段。
 * 同一 DTO 被新增/更新共用时，更新允许部分字段为 null，
 * 将必填约束限定在 Create 分组，避免影响更新链路。
 */
public interface OnCreate {
}
