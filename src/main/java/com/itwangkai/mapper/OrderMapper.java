package com.itwangkai.mapper;

import com.itwangkai.pojo.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface OrderMapper {

    @Select("select * from orders where merchant_id = #{merchantId} order by created_at desc")
    List<Order> list(String merchantId);

    /**
     * 订单分页查询，筛选条件下推 SQL 并用 LIMIT/OFFSET 分页。
     */
    @Select("""
            <script>
            select * from orders
            where merchant_id = #{merchantId}
            <if test="orderStatus != null and orderStatus != ''">
                and order_status = #{orderStatus}
            </if>
            <if test="paymentStatus != null and paymentStatus != ''">
                and payment_status = #{paymentStatus}
            </if>
            <if test="keyword != null and keyword != ''">
                and (
                    order_no like concat('%', #{keyword}, '%')
                    or customer_name like concat('%', #{keyword}, '%')
                    or customer_phone like concat('%', #{keyword}, '%')
                )
            </if>
            order by created_at desc, id
            limit #{offset}, #{pageSize}
            </script>
            """)
    List<Order> listByFilter(@Param("merchantId") String merchantId,
                             @Param("keyword") String keyword,
                             @Param("orderStatus") String orderStatus,
                             @Param("paymentStatus") String paymentStatus,
                             @Param("offset") int offset,
                             @Param("pageSize") int pageSize);

    /**
     * 按筛选条件统计订单数，供分页统计使用，避免把全表捞进内存。
     *
     * <p>关键字在库里按「订单号 / 客户姓名 / 客户电话」三列模糊匹配。
     */
    @Select("""
            <script>
            select count(*) from orders
            where merchant_id = #{merchantId}
            <if test="orderStatus != null and orderStatus != ''">
                and order_status = #{orderStatus}
            </if>
            <if test="paymentStatus != null and paymentStatus != ''">
                and payment_status = #{paymentStatus}
            </if>
            <if test="keyword != null and keyword != ''">
                and (
                    order_no like concat('%', #{keyword}, '%')
                    or customer_name like concat('%', #{keyword}, '%')
                    or customer_phone like concat('%', #{keyword}, '%')
                )
            </if>
            </script>
            """)
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("orderStatus") String orderStatus,
                       @Param("paymentStatus") String paymentStatus);

    /**
     * 统计筛选结果中某个订单状态的数量，用于订单页顶部统计卡片。
     */
    @Select("""
            <script>
            select count(*) from orders
            where merchant_id = #{merchantId}
            and order_status = #{orderStatus}
            <if test="paymentStatus != null and paymentStatus != ''">
                and payment_status = #{paymentStatus}
            </if>
            <if test="keyword != null and keyword != ''">
                and (
                    order_no like concat('%', #{keyword}, '%')
                    or customer_name like concat('%', #{keyword}, '%')
                    or customer_phone like concat('%', #{keyword}, '%')
                )
            </if>
            </script>
            """)
    long countByFilterAndStatus(@Param("merchantId") String merchantId,
                                @Param("keyword") String keyword,
                                @Param("orderStatus") String orderStatus,
                                @Param("paymentStatus") String paymentStatus);

    /**
     * 筛选后的订单 ID 列表，按创建时间倒序，供发货页跨订单与发货单联表筛选。
     */
    List<String> listIdsByShippingFilter(@Param("merchantId") String merchantId,
                                         @Param("keyword") String keyword,
                                         @Param("shippingStatus") String shippingStatus,
                                         @Param("orderStatuses") List<String> orderStatuses);

    /**
     * 按订单 ID 批量查询订单，结果顺序由调用方按传入 ID 顺序重排。
     */
    @Select("""
            <script>
            select * from orders
            where merchant_id = #{merchantId}
            and id in
            <foreach collection="ids" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    List<Order> listByIds(@Param("merchantId") String merchantId,
                          @Param("ids") List<String> ids);

    @Select("select * from orders where id = #{id} and merchant_id = #{merchantId}")
    Order getById(@Param("merchantId") String merchantId,
                  @Param("id") String id);

    @Update("update orders set order_status = #{orderStatus}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void updateStatus(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("orderStatus") String orderStatus,
                      @Param("updateTime") LocalDateTime updateTime);

    @Select("select customer_id as customerId, count(*) as orderCount, " +
            "coalesce(sum(total_amount), 0) as totalSpent, max(created_at) as lastOrderAt " +
            "from orders where merchant_id = #{merchantId} group by customer_id")
    List<Map<String, Object>> aggregateByCustomer(String merchantId);

    /**
     * 指定客户集合的下单聚合，供客户列表只对本页客户补齐下单数据。
     */
    @Select("""
            <script>
            select customer_id as customerId, count(*) as orderCount,
                   coalesce(sum(total_amount), 0) as totalSpent, max(created_at) as lastOrderAt
            from orders
            where merchant_id = #{merchantId} and customer_id in
            <foreach collection="customerIds" item="customerId" open="(" separator="," close=")">
                #{customerId}
            </foreach>
            group by customer_id
            </script>
            """)
    List<Map<String, Object>> aggregateByCustomerIds(@Param("merchantId") String merchantId,
                                                     @Param("customerIds") List<String> customerIds);

    /**
     * 单客户的下单聚合，供客户详情页使用（客户列表走 {@link #aggregateByCustomer}）。
     */
    @Select("select count(*) as orderCount, coalesce(sum(total_amount), 0) as totalSpent, " +
            "max(created_at) as lastOrderAt " +
            "from orders where merchant_id = #{merchantId} and customer_id = #{customerId}")
    Map<String, Object> aggregateByCustomerId(@Param("merchantId") String merchantId,
                                              @Param("customerId") String customerId);
}
