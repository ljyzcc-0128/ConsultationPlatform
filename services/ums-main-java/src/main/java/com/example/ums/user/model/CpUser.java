package com.example.ums.user.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 用户表实体（cp_user，全字段）。
 * 安全模块 LocalAuthProvider 按 (username, provider=LOCAL) 查询；
 * SSO 预留 provider/external_id 字段。
 */
@TableName("cp_user")
public class CpUser {

    @TableId(value = "user_id", type = IdType.INPUT)
    private String userId;

    private String username;

    private String displayName;

    private String email;

    /** JSON 数组字符串，如 ["USER","ADMIN"] */
    private String roles;

    private String status;

    private String provider;

    /** 部门编码（IAM ORG_SN），登录时若为空经 IAM4_Org_getOrg_JWT 按部门名称补全 */
    private String department;

    /** 部门名称（IAM ORG_NAME），推送晶彩卡片按市场部/产品部/供应链分组 */
    private String departmentName;

    private String externalId;

    /** LOCAL 模式密码哈希（BCrypt）；NULL=未设置密码，禁止密码登录 */
    private String passwordHash;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getRoles() { return roles; }
    public void setRoles(String roles) { this.roles = roles; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getDepartmentName() { return departmentName; }
    public void setDepartmentName(String departmentName) { this.departmentName = departmentName; }
    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
