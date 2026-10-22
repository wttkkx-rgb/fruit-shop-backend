package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 员工（登录用户）实体，对应 {@code user} 表。
 *
 * <p>注意：明文密码 {@link #password} 只作为登录入参使用，永不落库、
 * 也永不出参（已标 {@code WRITE_ONLY}）。库内只保存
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

    /**
     * 登录时前端传入的明文密码，仅用于当次校验。
     *
     * <p><b>为什么用 WRITE_ONLY 而不是 {@code @JsonIgnore}</b>（此处曾出过线上故障）：
     * Jackson 3 对 {@code @JsonIgnore} 的处理是<b>同时屏蔽读写两个方向</b>，
     * 导致 {@code /login} 收到的 password 被静默丢弃、永远是 null，
     * 登录接口固定报「请输入账号和密码」。
     * {@code WRITE_ONLY} 才精确表达这里的意图：只允许写入（接收前端入参），
     * 序列化时不出现在响应里。
     */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    /** 每个用户独立盐值，禁止出参（纯出参字段，只读方向屏蔽即可）。 */
    @JsonIgnore
    private String passwordSalt;

    /** 盐值 + 明文密码的 SHA-256 摘要，禁止出参（纯出参字段，只读方向屏蔽即可）。 */
    @JsonIgnore
    private String passwordHash;

    private String role;
    private LocalDate hireDate;
    private LocalDateTime lastLoginAt;
    private String status;

    /**
     * 是否必须先改密码才能正常使用系统。
     *
     * <p>管理员重置密码后置 {@code true}，员工登录时该标记随 JWT 一起签发，
     * 前端据此弹出不可关闭的改密框；本人改密成功后置回 {@code false}。
     *
     * <p>字段名与列名 {@code must_change_password} 由 MyBatis 的驼峰映射自动对应，
     * XML 里无需写 {@code resultMap}。
     */
    private Boolean mustChangePassword;
}
