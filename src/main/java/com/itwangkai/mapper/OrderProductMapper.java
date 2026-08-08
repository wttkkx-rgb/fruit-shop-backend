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

    @Select("<script>" +
            "select * from order_product where merchant_id = #{merchantId} " +
            "and order_id in " +
            "<foreach collection='orderIds' item='oid' open='(' separator=',' close=')'>#{oid}</foreach>" +
            " order by created_at" +
            "</script>")
    List<OrderProduct> listByOrderIds(@Param("merchantId") String merchantId,
                                      @Param("orderIds") List<String> orderIds);

    @Select("select * from order_product where id = #{id} and merchant_id = #{merchantId}")
    OrderProduct getById(@Param("merchantId") String merchantId,
                         @Param("id") String id);

    @Select("select product_id as productId, coalesce(sum(subtotal), 0) as revenue " +
            "from order_product where merchant_id = #{merchantId} group by product_id")
    List<Map<String, Object>> sumRevenueByProduct(String merchantId);
}
