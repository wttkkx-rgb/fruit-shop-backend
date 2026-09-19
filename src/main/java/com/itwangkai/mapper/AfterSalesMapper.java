package com.itwangkai.mapper;

import com.itwangkai.pojo.AfterSales;
import com.itwangkai.utils.JsonStringArrayTypeHandler;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AfterSalesMapper {

    @Results(id = "afterSalesMap", value = {
            @Result(column = "evidence_images", property = "evidenceImages",
                    typeHandler = JsonStringArrayTypeHandler.class)
    })
    @Select("select * from after_sales where merchant_id = #{merchantId} order by created_at desc")
    List<AfterSales> list(String merchantId);

    /**
     * 分页查询售后单，关键字与类型、状态条件下推到 SQL。
     *
     * <p>关键字需要匹配订单号和客户姓名，这两列在 orders 表上，因此用 EXISTS
     * 子查询而不是把全部售后单读进内存再逐条回查订单。
     * 商品名匹配同理，走 order_product 的 EXISTS。
     */
    @ResultMap("com.itwangkai.mapper.AfterSalesMapper.afterSalesMap")
    @Select("""
            <script>
            select a.* from after_sales a
            where a.merchant_id = #{merchantId}
            <if test="keyword != null and keyword != ''">
                and (
                    a.after_sales_no like concat('%', #{keyword}, '%')
                    or exists (
                        select 1 from orders o
                        where o.merchant_id = a.merchant_id
                        and o.id = a.order_id
                        and (
                            o.order_no like concat('%', #{keyword}, '%')
                            or o.customer_name like concat('%', #{keyword}, '%')
                        )
                    )
                    or exists (
                        select 1 from order_product op
                        where op.merchant_id = a.merchant_id
                        and op.id = a.order_product_id
                        and op.product_name like concat('%', #{keyword}, '%')
                    )
                )
            </if>
            <if test="afterSalesType != null and afterSalesType != ''">
                and a.after_sales_type = #{afterSalesType}
            </if>
            <if test="status != null and status != ''">
                and a.status = #{status}
            </if>
            order by a.created_at desc, a.id
            </script>
            """)
    List<AfterSales> listByFilter(@Param("merchantId") String merchantId,
                                  @Param("keyword") String keyword,
                                  @Param("afterSalesType") String afterSalesType,
                                  @Param("status") String status);

    /** 与 {@link #listByFilter} 同条件的总数。 */
    @Select("""
            <script>
            select count(*) from after_sales a
            where a.merchant_id = #{merchantId}
            <if test="keyword != null and keyword != ''">
                and (
                    a.after_sales_no like concat('%', #{keyword}, '%')
                    or exists (
                        select 1 from orders o
                        where o.merchant_id = a.merchant_id
                        and o.id = a.order_id
                        and (
                            o.order_no like concat('%', #{keyword}, '%')
                            or o.customer_name like concat('%', #{keyword}, '%')
                        )
                    )
                    or exists (
                        select 1 from order_product op
                        where op.merchant_id = a.merchant_id
                        and op.id = a.order_product_id
                        and op.product_name like concat('%', #{keyword}, '%')
                    )
                )
            </if>
            <if test="afterSalesType != null and afterSalesType != ''">
                and a.after_sales_type = #{afterSalesType}
            </if>
            <if test="status != null and status != ''">
                and a.status = #{status}
            </if>
            </script>
            """)
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("afterSalesType") String afterSalesType,
                       @Param("status") String status);

    /**
     * 售后页顶部统计。processingCount 按原实现口径 = processing + approved。
     */
    @Select("""
            <script>
            select
                count(*) as total,
                coalesce(sum(case when a.status = 'pending' then 1 else 0 end), 0) as pendingCount,
                coalesce(sum(case when a.status in ('processing', 'approved') then 1 else 0 end), 0) as processingCount,
                coalesce(sum(case when a.status = 'completed' then 1 else 0 end), 0) as completedCount
            from after_sales a
            where a.merchant_id = #{merchantId}
            <if test="keyword != null and keyword != ''">
                and (
                    a.after_sales_no like concat('%', #{keyword}, '%')
                    or exists (
                        select 1 from orders o
                        where o.merchant_id = a.merchant_id
                        and o.id = a.order_id
                        and (
                            o.order_no like concat('%', #{keyword}, '%')
                            or o.customer_name like concat('%', #{keyword}, '%')
                        )
                    )
                    or exists (
                        select 1 from order_product op
                        where op.merchant_id = a.merchant_id
                        and op.id = a.order_product_id
                        and op.product_name like concat('%', #{keyword}, '%')
                    )
                )
            </if>
            <if test="afterSalesType != null and afterSalesType != ''">
                and a.after_sales_type = #{afterSalesType}
            </if>
            <if test="status != null and status != ''">
                and a.status = #{status}
            </if>
            </script>
            """)
    Map<String, Object> statisticsByFilter(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword,
                                           @Param("afterSalesType") String afterSalesType,
                                           @Param("status") String status);

    /**
     * 批量补齐售后单的订单号 / 客户信息，替代逐条回查 orders。
     */
    @ResultMap("com.itwangkai.mapper.AfterSalesMapper.afterSalesMap")
    @Select("""
            <script>
            select * from after_sales
            where merchant_id = #{merchantId} and id in
            <foreach collection="ids" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    List<AfterSales> listByIds(@Param("merchantId") String merchantId,
                               @Param("ids") List<String> ids);

    @ResultMap("com.itwangkai.mapper.AfterSalesMapper.afterSalesMap")
    @Select("select * from after_sales where id = #{id} and merchant_id = #{merchantId}")
    AfterSales getById(@Param("merchantId") String merchantId,
                       @Param("id") String id);

    @Update("update after_sales set status = #{status}, merchant_remark = #{merchantRemark}, " +
            "update_time = #{updateTime} where id = #{id} and merchant_id = #{merchantId}")
    void updateStatus(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("status") String status,
                      @Param("merchantRemark") String merchantRemark,
                      @Param("updateTime") LocalDateTime updateTime);
}
