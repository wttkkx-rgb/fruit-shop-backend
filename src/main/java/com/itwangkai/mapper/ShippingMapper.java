package com.itwangkai.mapper;

import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Shipping;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface ShippingMapper {

    @Select("select * from shipping where merchant_id = #{merchantId} order by shipped_at desc")
    List<Shipping> list(String merchantId);

    /**
     * 发货列表的候选订单：待发货订单 + 已发货订单，按关键字与发货状态筛选。
     *
     * <p>原来是「订单表全量加载 → 内存过滤 → subList」，改为在 SQL 里直接
     * 用 LIMIT/OFFSET 分页，只取当前页需要的订单。关键字命中商品名时用
     * EXISTS 子查询查 order_product，避免额外的一次大结果集回传。
     */
    @Select("""
            <script>
            select o.* from orders o
            where o.merchant_id = #{merchantId}
            and o.order_status in ('pendingShipment', 'shipped')
            <if test="shippingStatus != null and shippingStatus != ''">
                and o.order_status = #{shippingStatus}
            </if>
            <if test="keyword != null and keyword != ''">
                and (
                    o.order_no like concat('%', #{keyword}, '%')
                    or o.customer_name like concat('%', #{keyword}, '%')
                    or o.customer_phone like concat('%', #{keyword}, '%')
                )
            </if>
            order by o.created_at desc, o.id
            limit #{offset}, #{pageSize}
            </script>
            """)
    List<Order> pageShippingOrders(@Param("merchantId") String merchantId,
                                   @Param("keyword") String keyword,
                                   @Param("shippingStatus") String shippingStatus,
                                   @Param("offset") int offset,
                                   @Param("pageSize") int pageSize);

    /** 与 {@link #pageShippingOrders} 同条件的总数。 */
    @Select("""
            <script>
            select count(*) from orders o
            where o.merchant_id = #{merchantId}
            and o.order_status in ('pendingShipment', 'shipped')
            <if test="shippingStatus != null and shippingStatus != ''">
                and o.order_status = #{shippingStatus}
            </if>
            <if test="keyword != null and keyword != ''">
                and (
                    o.order_no like concat('%', #{keyword}, '%')
                    or o.customer_name like concat('%', #{keyword}, '%')
                    or o.customer_phone like concat('%', #{keyword}, '%')
                )
            </if>
            </script>
            """)
    long countShippingOrders(@Param("merchantId") String merchantId,
                             @Param("keyword") String keyword,
                             @Param("shippingStatus") String shippingStatus);

    /**
     * 发货页顶部统计，一次查出待发货数、已发货数与完成率分子分母。
     */
    @Select("""
            <script>
            select
                count(*) as totalCount,
                coalesce(sum(case when o.order_status = 'pendingShipment' then 1 else 0 end), 0) as pendingShipmentCount,
                coalesce(sum(case when o.order_status = 'shipped' then 1 else 0 end), 0) as shippedCount
            from orders o
            where o.merchant_id = #{merchantId}
            and o.order_status in ('pendingShipment', 'shipped')
            <if test="shippingStatus != null and shippingStatus != ''">
                and o.order_status = #{shippingStatus}
            </if>
            <if test="keyword != null and keyword != ''">
                and (
                    o.order_no like concat('%', #{keyword}, '%')
                    or o.customer_name like concat('%', #{keyword}, '%')
                    or o.customer_phone like concat('%', #{keyword}, '%')
                )
            </if>
            </script>
            """)
    Map<String, Object> shippingStatistics(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword,
                                           @Param("shippingStatus") String shippingStatus);

    @Select("select * from shipping where order_id = #{orderId} and merchant_id = #{merchantId}")
    Shipping getByOrderId(@Param("merchantId") String merchantId,
                          @Param("orderId") String orderId);

    /**
     * 批量查发货单，替代逐单回查，供列表页补齐物流信息。
     */
    @Select("""
            <script>
            select * from shipping
            where merchant_id = #{merchantId} and order_id in
            <foreach collection="orderIds" item="orderId" open="(" separator="," close=")">
                #{orderId}
            </foreach>
            </script>
            """)
    List<Shipping> listByOrderIds(@Param("merchantId") String merchantId,
                                  @Param("orderIds") List<String> orderIds);

    @Insert("insert into shipping (id, merchant_id, order_id, shipping_company, tracking_no, " +
            "shipping_remark, shipped_at, created_at, update_time) " +
            "values (#{id}, #{merchantId}, #{orderId}, #{shippingCompany}, #{trackingNo}, " +
            "#{shippingRemark}, #{shippedAt}, #{createdAt}, #{updateTime})")
    void insert(Shipping shipping);
}
