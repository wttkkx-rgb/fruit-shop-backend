package com.itwangkai.mapper;

import com.itwangkai.pojo.Emp;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface EmpMapper {
    // 查询所有员工
    public List<Emp> list(String name, String gender, LocalDate hireDate, LocalDateTime lastLoginAt);

    // 新增员工
    @Insert("insert into employee(name, avatar, gender, username, password, role, hire_date, last_login_at, status) " +
            "values(#{name}, #{avatar}, #{gender}, #{username}, #{password}, #{role}, #{hireDate}, #{lastLoginAt}, #{status})")
    void insert(Emp emp);

    // 批量删除
    void delete(List<Integer> ids);

    // 根据id查询员工
    @Select("select * from employee where id = #{id}")
    Emp getById(Integer id);

    // 更新员工
    void update(Emp emp);

    // 根据用户名和密码查询员工
    @Select("select * from employee where username = #{username} and password = #{password}")
    Emp getByUsernameAndPassword(Emp emp);
}
