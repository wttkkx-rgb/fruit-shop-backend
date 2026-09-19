package com.itwangkai.mapper;

import com.itwangkai.pojo.Emp;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 员工（登录用户）Mapper，对应 {@code user} 表。
 *
 * <p>SQL 统一定义在本接口的注解上，不再与 EmpMapper.xml 重复。原 XML 中的
 * {@code hire_date = #{hireDate}} 精确匹配日期、{@code employee} 表名等
 * 与当前表结构不符的定义已废弃。
 */
@Mapper
public interface EmpMapper {

    /** 员工列表，按名称模糊 / 角色 / 状态筛选。 */
    List<Emp> list(@Param("name") String name,
                   @Param("gender") String gender,
                   @Param("hireDate") LocalDateTime hireDate,
                   @Param("lastLoginAt") LocalDateTime lastLoginAt);

    /** 新增员工，密码以盐值 + 摘要形式存储。 */
    void insert(Emp emp);

    /** 批量删除。 */
    void delete(@Param("ids") List<String> ids);

    /** 按主键查询。 */
    @Select("select * from `user` where id = #{id}")
    Emp getById(String id);

    /** 更新员工信息。 */
    void update(Emp emp);

    /**
     * 登录校验：用库内盐值 + 前端明文密码计算 SHA-256，与库内摘要比对。
     *
     * <p>明文密码不参与 SQL 比对，也不落库。
     */
    @Select("select * from `user` "
            + "where username = #{username} and status = 'active' "
            + "and password_hash = SHA2(CONCAT(password_salt, #{password}), 256)")
    Emp getByUsernameAndPassword(Emp emp);

    /** 登录成功后更新最后登录时间。 */
    @Update("update `user` set last_login_at = #{lastLoginAt} where id = #{id}")
    void updateLastLoginAt(@Param("id") String id,
                           @Param("lastLoginAt") LocalDateTime lastLoginAt);

    /** 按用户名查询，用于新增时判重。 */
    @Select("select count(*) from `user` where username = #{username}")
    long countByUsername(@Param("username") String username);
}
