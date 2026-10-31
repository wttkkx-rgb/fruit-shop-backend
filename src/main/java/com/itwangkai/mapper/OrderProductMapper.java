package com.itwangkai.mapper;

import com.itwangkai.pojo.OrderProduct;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface OrderProductMapper {

    @Select("select * from order_product where merchant_id = #{merchantId} " +
            "and order_id = #{orderId} order by created_at")
    List<OrderProduct> listByOrderId(@Param("merchantId") String merchantId,
                                     @Param("orderId") String orderId);

    List<OrderProduct> listByOrderIds(@Param("merchantId") String merchantId,
                                      @Param("orderIds") List<String> orderIds);

    @Select("select * from order_product where id = #{id} and merchant_id = #{merchantId}")
    OrderProduct getById(@Param("merchantId") String merchantId,
                         @Param("id") String id);

    /**
     * 按主键批量查询订单商品行，供售后列表一次性补齐商品信息。
     */
    List<OrderProduct> listByIds(@Param("merchantId") String merchantId,
                                 @Param("ids") List<String> ids);

    @Select("select product_id as productId, coalesce(sum(subtotal), 0) as revenue, "
            + "coalesce(sum(quantity), 0) as salesQuantity "
            + "from order_product where merchant_id = #{merchantId} group by product_id")
    List<Map<String, Object>> sumRevenueByProduct(String merchantId);

    /**
     * 按商品 ID 集合反查订单 ID，供库存/商品相关筛选复用。
     */
    List<String> listOrderIdsByProductIds(@Param("merchantId") String merchantId,
                                          @Param("productIds") List<String> productIds);
}
