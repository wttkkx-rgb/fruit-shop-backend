package com.itwangkai.mapper;

import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Shipping;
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
    List<Order> pageShippingOrders(@Param("merchantId") String merchantId,
                                   @Param("keyword") String keyword,
                                   @Param("shippingStatus") String shippingStatus,
                                   @Param("offset") int offset,
                                   @Param("pageSize") int pageSize);

    /** 与 {@link #pageShippingOrders} 同条件的总数。 */
    long countShippingOrders(@Param("merchantId") String merchantId,
                             @Param("keyword") String keyword,
                             @Param("shippingStatus") String shippingStatus);

    /**
     * 发货页顶部统计，一次查出待发货数、已发货数与完成率分子分母。
     */
    Map<String, Object> shippingStatistics(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword,
                                           @Param("shippingStatus") String shippingStatus);

    @Select("select * from shipping where order_id = #{orderId} and merchant_id = #{merchantId}")
    Shipping getByOrderId(@Param("merchantId") String merchantId,
                          @Param("orderId") String orderId);

    /**
     * 按物流单号查发货单。
     *
     * <p>用于发货前给出「单号已被占用」的可读提示 —— {@code shipping} 上有
     * 唯一索引 {@code uk_shipping_merchant_tracking(merchant_id, tracking_no)}，
     * 直接插会抛 {@code DuplicateKeyException}，其原始 message 是整段 SQL 与文件路径。
     */
    @Select("select * from shipping where merchant_id = #{merchantId} and tracking_no = #{trackingNo} limit 1")
    Shipping getByTrackingNo(@Param("merchantId") String merchantId,
                             @Param("trackingNo") String trackingNo);

    /**
     * 批量查发货单，替代逐单回查，供列表页补齐物流信息。
     */
    List<Shipping> listByOrderIds(@Param("merchantId") String merchantId,
                                  @Param("orderIds") List<String> orderIds);

    void insert(Shipping shipping);
}
