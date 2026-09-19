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

    /**
     * 按主键批量查询订单商品行，供售后列表一次性补齐商品信息。
     */
    @Select("<script>" +
            "select * from order_product where merchant_id = #{merchantId} " +
            "and id in " +
            "<foreach collection='ids' item='pid' open='(' separator=',' close=')'>#{pid}</foreach>" +
            "</script>")
    List<OrderProduct> listByIds(@Param("merchantId") String merchantId,
                                 @Param("ids") List<String> ids);

    @Select("select product_id as productId, coalesce(sum(subtotal), 0) as revenue " +
            "from order_product where merchant_id = #{merchantId} group by product_id")
    List<Map<String, Object>> sumRevenueByProduct(String merchantId);

    /**
     * 按商品名模糊匹配，返回命中的订单 ID。
     *
     * <p>用于把「订单号 / 客户 / 商品名」三选一的关键字搜索下推到数据库，
     * 而不是先把全部订单和商品行读进内存再过滤。
     */
    @Select("select distinct order_id from order_product " +
            "where merchant_id = #{merchantId} and product_name like concat('%', #{keyword}, '%')")
    List<String> listOrderIdsByProductName(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword);

    /** 按商品 ID 集合反查订单 ID，供库存/商品相关筛选复用。 */
    @Select("<script>" +
            "select distinct order_id from order_product where merchant_id = #{merchantId} " +
            "and product_id in " +
            "<foreach collection='productIds' item='pid' open='(' separator=',' close=')'>#{pid}</foreach>" +
            "</script>")
    List<String> listOrderIdsByProductIds(@Param("merchantId") String merchantId,
                                          @Param("productIds") List<String> productIds);
}
