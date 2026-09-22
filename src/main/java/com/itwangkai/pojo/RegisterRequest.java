package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 自助注册请求体。
 *
 * <p><b>为什么单独建一个类，而不是直接复用 {@link Emp}</b>：
 * {@code Emp} 上有 {@code id / merchantId / role / status / hireDate / lastLoginAt}
 * 等由服务端决定的字段。如果注册接口直接收 {@code Emp}，这些字段就会成为
 * 可被客户端写入的入参（mass assignment），日后只要有人在 Service 里少写一行
 * 「忽略客户端传的 role」，注册接口立刻变成<b>自助提权</b>入口。
 * 这里把入参收窄成三个字段，从类型上就不可能收到角色、状态或主键。
 *
 * <p>角色固定为员工、状态固定为正常，由
 * {@code EmpServiceImpl#register} 写死，不由请求决定。
 */
@Data
public class RegisterRequest {

    /** 登录账号，注册后不可改（也是登录凭据）。 */
    private String username;

    /**
     * 明文密码，仅用于当次计算盐值与摘要，不落库、不出参。
     *
     * <p>必须用 {@code WRITE_ONLY} 而不是 {@code @JsonIgnore}：Jackson 3 的
     * {@code @JsonIgnore} 会同时屏蔽读写两个方向，入参会被静默丢弃
     * （项目里 {@code Emp.password} 曾因此导致登录接口恒定报「请输入账号和密码」）。
     */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    /** 显示名称（姓名 / 昵称），列表与顶部用户菜单展示用。 */
    private String name;
}
