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
}
