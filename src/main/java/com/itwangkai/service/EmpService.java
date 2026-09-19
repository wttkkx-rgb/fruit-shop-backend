package com.itwangkai.service;

import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.PageBean;

import java.time.LocalDateTime;
import java.util.List;

public interface EmpService {
    // 分页查询员工
    PageBean page(Integer page, Integer pageSize, String name, String gender,
                  LocalDateTime hireDate, LocalDateTime lastLoginAt);

    // 添加员工
    void add(Emp emp);

    //批量删除员工
    void delete(List<String> ids);

    // 根据id查询员工
    Emp getById(String id);

    // 更新员工
    void update(Emp emp);

    // 登录
    Emp login(Emp emp);
}
