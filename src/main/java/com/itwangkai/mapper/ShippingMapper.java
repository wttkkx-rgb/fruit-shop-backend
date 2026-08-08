package com.itwangkai.mapper;

import com.itwangkai.pojo.Shipping;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ShippingMapper {

    @Select("select * from shipping where merchant_id = #{merchantId} order by shipped_at desc")
    List<Shipping> list(String merchantId);

    @Select("select * from shipping where order_id = #{orderId} and merchant_id = #{merchantId}")
    Shipping getByOrderId(@Param("merchantId") String merchantId,
                          @Param("orderId") String orderId);

    @Insert("insert into shipping (id, merchant_id, order_id, shipping_company, tracking_no, " +
            "shipping_remark, shipped_at, created_at, update_time) " +
            "values (#{id}, #{merchantId}, #{orderId}, #{shippingCompany}, #{trackingNo}, " +
            "#{shippingRemark}, #{shippedAt}, #{createdAt}, #{updateTime})")
    void insert(Shipping shipping);
}
