package com.itwangkai.mapper;

import com.itwangkai.pojo.Emp;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 员工（登录用户）Mapper，对应 {@code user} 表。
 *
 * <p><b>SQL 分布在注解与 XML 两处，两者按方法名互补、不重叠</b>（MyBatis 对同一
 * namespace 下的重复 statement id 会直接启动失败，所以「两处都有」是不可能的）：
 * <ul>
 *   <li>本接口注解：{@link #getById}、{@link #updateLastLoginAt}、{@link #countByUsername}
 *       —— 都是两行以内、无动态条件的短 SQL</li>
 *   <li>{@code resources/mapper/EmpMapper.xml}：{@code list}、{@code insert}、
 *       {@code delete}、{@code update} —— 含 {@code <if>} 动态条件或多列插入</li>
 * </ul>
 * 这是项目的统一约定：注解块跨度 &gt; 2 行就必须挪到 XML。
 *
 * <p>⚠️ XML 里引用了 {@code avatar / gender / hire_date} 三列，而 {@code user} 表
 * 曾经<b>没有</b>这三列（它们只在遗留的 employee 表上），导致新增员工与带条件筛选
 * 直接 500 {@code Unknown column}。已于 2026-09-22 由
 * {@code Website/database/mysql/07_add_user_profile_columns.sql} 补齐。
 * 改动本接口或 XML 时注意：这类「列名只出现在 SQL 文本里」的错误编译期和单测都发现不了，
 * 必须跑真实接口。
 */
@Mapper
public interface EmpMapper {

    /**
     * 员工列表，按名称模糊 / 入职日期 / 最后登录时间筛选。
     *
     * <p>SQL 在 {@code EmpMapper.xml}（含 {@code <if>} 动态条件，超过注解可读范围）。
     */
    List<Emp> list(@Param("name") String name,
                   @Param("gender") String gender,
                   @Param("hireDate") LocalDateTime hireDate,
                   @Param("lastLoginAt") LocalDateTime lastLoginAt);

    /**
     * 新增员工，密码以盐值 + 摘要形式存储。
     *
     * <p>SQL 在 {@code EmpMapper.xml}。
     */
    void insert(Emp emp);

    /**
     * 批量删除。
     *
     * <p>返回实际删除行数：调用方必须检查它。传了不存在的 id 时 DELETE 影响 0 行，
     * 若不检查就会「接口报 success、数据其实没删」。
     *
     * <p>SQL 在 {@code EmpMapper.xml}。
     */
    int delete(@Param("ids") List<String> ids);

    /** 按主键查询。 */
    @Select("select * from `user` where id = #{id}")
    Emp getById(String id);

    /**
     * 更新员工信息。
     *
     * <p>SQL 在 {@code EmpMapper.xml}：改密时必须同时写入盐值与摘要，
     * 不允许出现「只写 password_hash 不写 password_salt」的中间态。
     */
    void update(Emp emp);

    /**
     * 按登录账号取员工（仅 active），供登录时在 Java 侧校验密码。
     *
     * <p>取代原先在 SQL 里用 SHA2 比对密码的 {@code getByUsernameAndPassword}：
     * 密码升级为 BCrypt 后，校验（以及存量账号的登录时迁移）必须在 Java 侧完成，
     * 单一 SQL 无法同时兼容两种算法。明文密码不再进 SQL。
     */
    @Select("select * from `user` where username = #{username} and status = 'active'")
    Emp getByUsername(String username);

    /** 登录成功后更新最后登录时间。 */
    @Update("update `user` set last_login_at = #{lastLoginAt} where id = #{id}")
    void updateLastLoginAt(@Param("id") String id,
                           @Param("lastLoginAt") LocalDateTime lastLoginAt);

    /** 按用户名查询，用于新增时判重。 */
    @Select("select count(*) from `user` where username = #{username}")
    long countByUsername(@Param("username") String username);

    // ------------------------------------------------------------------
    // 统计卡片用的全库计数。
    //
    // 之前前端拿「本页 8 条」去算正常/停用/管理员，与「总数」取全库对不上，
    // 页面上于是出现「21 个员工、只有 8 个正常」这种自相矛盾的数。
    // 这几个查询统一按全库口径，且都限定 merchant_id。
    // ------------------------------------------------------------------

    @Select("select count(*) from `user` where merchant_id = #{merchantId}")
    long countAll(@Param("merchantId") String merchantId);

    @Select("select count(*) from `user` where merchant_id = #{merchantId} and status = 'active'")
    long countActive(@Param("merchantId") String merchantId);

    @Select("select count(*) from `user` where merchant_id = #{merchantId} and role = 'admin'")
    long countAdmin(@Param("merchantId") String merchantId);
}
