package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 员工（登录用户）实体，对应 {@code user} 表。
 *
 * <p>注意：明文密码 {@link #password} 只作为登录入参使用，永不落库、
 * 也永不出参（已标 {@link JsonIgnore}）。库内只保存
 * {@link #passwordSalt} 与 {@link #passwordHash}。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Emp {
    private String id;

    /** 商家隔离键，登录成功后写入 JWT，后续请求据此隔离数据 */
    private String merchantId;

    private String name;
    private String avatar;
    private String gender;
    private String username;

    /** 登录时前端传入的明文密码，仅用于当次校验 */
    @JsonIgnore
    private String password;

    /** 每个用户独立盐值，禁止出参 */
    @JsonIgnore
    private String passwordSalt;

    /** 盐值 + 明文密码的 SHA-256 摘要，禁止出参 */
    @JsonIgnore
    private String passwordHash;

    private String role;
    private LocalDate hireDate;
    private LocalDateTime lastLoginAt;
    private String status;
}
