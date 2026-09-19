package com.itwangkai.mapper;

import com.itwangkai.pojo.Customer;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface CustomerMapper {

    @Select("select * from customer where merchant_id = #{merchantId} order by update_time desc")
    List<Customer> list(String merchantId);

    /**
     * 分页查询客户，关键字与会员等级、状态条件全部下推到 SQL。
     *
     * <p>关键字匹配姓名 / 手机号 / 城市，与原来的内存实现保持一致；
     * 「偏好标签」的匹配改为用 EXISTS 子查询查 customer_tag，避免为了搜索
     * 标签而把全部客户读进内存。
     */
    @Select("""
            <script>
            select c.* from customer c
            where c.merchant_id = #{merchantId}
            <if test="keyword != null and keyword != ''">
                and (
                    c.name like concat('%', #{keyword}, '%')
                    or c.phone like concat('%', #{keyword}, '%')
                    or c.city like concat('%', #{keyword}, '%')
                    or exists (
                        select 1 from customer_tag t
                        where t.merchant_id = c.merchant_id
                        and t.customer_id = c.id
                        and t.tag_name like concat('%', #{keyword}, '%')
                    )
                )
            </if>
            <if test="memberLevel != null and memberLevel != ''">
                and c.member_level = #{memberLevel}
            </if>
            <if test="status != null and status != ''">
                and c.status = #{status}
            </if>
            order by c.update_time desc, c.id
            </script>
            """)
    List<Customer> listByFilter(@Param("merchantId") String merchantId,
                                @Param("keyword") String keyword,
                                @Param("memberLevel") String memberLevel,
                                @Param("status") String status);

    /** 与 {@link #listByFilter} 同条件的总数。 */
    @Select("""
            <script>
            select count(*) from customer c
            where c.merchant_id = #{merchantId}
            <if test="keyword != null and keyword != ''">
                and (
                    c.name like concat('%', #{keyword}, '%')
                    or c.phone like concat('%', #{keyword}, '%')
                    or c.city like concat('%', #{keyword}, '%')
                    or exists (
                        select 1 from customer_tag t
                        where t.merchant_id = c.merchant_id
                        and t.customer_id = c.id
                        and t.tag_name like concat('%', #{keyword}, '%')
                    )
                )
            </if>
            <if test="memberLevel != null and memberLevel != ''">
                and c.member_level = #{memberLevel}
            </if>
            <if test="status != null and status != ''">
                and c.status = #{status}
            </if>
            </script>
            """)
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("memberLevel") String memberLevel,
                       @Param("status") String status);

    /**
     * 客户页顶部统计：总数、VIP 数、复购数、累计消费。
     *
     * <p>复购口径为「下单次数 &gt;= 2」，下单次数来自 orders 聚合，
     * 因此这里用 LEFT JOIN 聚合子查询一次性算出来，替代原来先补齐
     * 每个客户的下单数据再在内存里统计的做法。
     */
    @Select("""
            <script>
            select
                count(*) as totalCustomerCount,
                coalesce(sum(case when c.member_level = 'vip' then 1 else 0 end), 0) as vipCount,
                coalesce(sum(case when coalesce(o.order_count, 0) &gt;= 2 then 1 else 0 end), 0) as repeatCustomerCount,
                coalesce(sum(coalesce(o.total_spent, 0)), 0) as totalSpent
            from customer c
            left join (
                select customer_id,
                       count(*) as order_count,
                       coalesce(sum(total_amount), 0) as total_spent
                from orders
                where merchant_id = #{merchantId}
                group by customer_id
            ) o on o.customer_id = c.id
            where c.merchant_id = #{merchantId}
            <if test="keyword != null and keyword != ''">
                and (
                    c.name like concat('%', #{keyword}, '%')
                    or c.phone like concat('%', #{keyword}, '%')
                    or c.city like concat('%', #{keyword}, '%')
                    or exists (
                        select 1 from customer_tag t
                        where t.merchant_id = c.merchant_id
                        and t.customer_id = c.id
                        and t.tag_name like concat('%', #{keyword}, '%')
                    )
                )
            </if>
            <if test="memberLevel != null and memberLevel != ''">
                and c.member_level = #{memberLevel}
            </if>
            <if test="status != null and status != ''">
                and c.status = #{status}
            </if>
            </script>
            """)
    Map<String, Object> statisticsByFilter(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword,
                                           @Param("memberLevel") String memberLevel,
                                           @Param("status") String status);

    @Select("select * from customer where id = #{id} and merchant_id = #{merchantId}")
    Customer getById(@Param("merchantId") String merchantId,
                     @Param("id") String id);

    @Update("update customer set member_level = #{memberLevel}, status = #{status}, " +
            "remark = #{remark}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void updateProfile(@Param("merchantId") String merchantId,
                       @Param("id") String id,
                       @Param("memberLevel") String memberLevel,
                       @Param("status") String status,
                       @Param("remark") String remark,
                       @Param("updateTime") LocalDateTime updateTime);
}
