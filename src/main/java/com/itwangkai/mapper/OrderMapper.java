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
     * AI 助手页顶部的经营概览数字，一次聚合查询取齐。
     *
     * <p>取代原先把整张订单表读进 JVM 再 stream 过滤的做法——那在订单量
     * 增长后是每次进 AI 页都全表扫内存。今日口径按 created_at 的日期判断。
     */
    @Select("select "
            + " ifnull(sum(case when date(created_at) = #{statsDate} then total_amount end), 0) as todaySales, "
            + " coalesce(sum(case when date(created_at) = #{statsDate} then 1 else 0 end), 0) as todayOrderCount, "
            + " coalesce(sum(case when order_status = 'pendingShipment' then 1 else 0 end), 0) as pendingShipmentCount "
            + "from orders where merchant_id = #{merchantId}")
    Map<String, Object> overviewStatistics(@Param("merchantId") String merchantId,
                                           @Param("statsDate") java.time.LocalDate statsDate);

    /**
     * 订单分页查询，筛选条件下推 SQL 并用 LIMIT/OFFSET 分页。
     */
    List<Order> listByFilter(@Param("merchantId") String merchantId,
                             @Param("keyword") String keyword,
                             @Param("orderStatus") String orderStatus,
                             @Param("paymentStatus") String paymentStatus,
                             @Param("offset") int offset,
                             @Param("pageSize") int pageSize,
                             @Param("orderBy") String orderBy);

    /**
     * 按筛选条件统计订单数，供分页统计使用，避免把全表捞进内存。
     *
     * <p>关键字在库里按「订单号 / 客户姓名 / 客户电话 / 下单商品名」四路模糊匹配。
     * 商品名走 {@code order_product} 的 EXISTS 子查询而不是 join：
     * 一单多商品时 join 会让同一订单出现多行，count 与 list 一起被放大。
     */
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("orderStatus") String orderStatus,
                       @Param("paymentStatus") String paymentStatus);

    /**
     * 统计筛选结果中某个订单状态的数量，用于订单页顶部统计卡片。
     *
     * <p>{@code orderStatus} 是「卡片自己要统计的那个状态」，
     * {@code filterOrderStatus} 是「页面上订单状态下拉选的筛选值」。
     * 页面上选中某个状态时，只有对应那张卡片有数，其余归零 ——
     * 这样卡片数字与表格内容始终是同一批数据。
     */
    long countByFilterAndStatus(@Param("merchantId") String merchantId,
                                @Param("keyword") String keyword,
                                @Param("orderStatus") String orderStatus,
                                @Param("paymentStatus") String paymentStatus,
                                @Param("filterOrderStatus") String filterOrderStatus);

    /**
     * 按订单 ID 批量查询订单，结果顺序由调用方按传入 ID 顺序重排。
     */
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

    List<Map<String, Object>> aggregateByCustomer(String merchantId);

    /**
     * 指定客户集合的下单聚合，供客户列表只对本页客户补齐下单数据。
     */
    List<Map<String, Object>> aggregateByCustomerIds(@Param("merchantId") String merchantId,
                                                     @Param("customerIds") List<String> customerIds);

    /**
     * 单客户的下单聚合，供客户详情页使用（客户列表走 {@link #aggregateByCustomer}）。
     */
    Map<String, Object> aggregateByCustomerId(@Param("merchantId") String merchantId,
                                              @Param("customerId") String customerId);
}
