package com.example.ums.user.dto;

import jakarta.validation.constraints.Email;

import java.util.List;

public record UserUpdateRequest(
        String displayName,
        @Email(message = "邮箱格式不正确") String email,
        List<String> roles,
        String status,
        String department,
        String departmentName) {
}
