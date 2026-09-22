package com.itwangkai.service;

import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;
import com.itwangkai.pojo.RegisterRequest;

import java.time.LocalDateTime;
import java.util.List;

public interface EmpService {
    // 分页查询员工
    PageBean page(Integer page, Integer pageSize, String name, String gender,
                  LocalDateTime hireDate, LocalDateTime lastLoginAt);

    // 添加员工
    void add(Emp emp);

    /**
     * 自助注册：未登录状态下由注册接口调用。
     *
     * <p>与 {@link #add(Emp)} 的区别是「谁来决定角色」：{@code add} 由管理员调用，
     * 角色取自请求；注册由用户自己调用，角色<b>强制为员工</b>、状态强制为正常，
     * 请求里根本传不进来。
     *
     * @param request 仅含账号、密码、显示名称
     * @return 落库后的用户（不含密码字段），供接口回显
     */
    Emp register(RegisterRequest request);

    //批量删除员工
    void delete(List<String> ids);

    // 根据id查询员工
    Emp getById(String id);

    // 更新员工
    void update(Emp emp);

    // 登录
    Emp login(Emp emp);
}
