package com.itwangkai.mapper;

import com.itwangkai.pojo.Customer;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CustomerMapper {

    @Select("select * from customer where merchant_id = #{merchantId} order by update_time desc")
    List<Customer> list(String merchantId);

    @Select("select * from customer where id = #{id} and merchant_id = #{merchantId}")
    Customer getById(@Param("merchantId") String merchantId,
                     @Param("id") String id);

    @Update("update customer set member_level = #{memberLevel}, status = #{status}, " +
            "remark = #{remark}, update_time = #{updateTime} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void updateProfile(@Param("merchantId") String merchantId,
                       @Param("id") String id,
                       @Param("memberLevel") String memberLevel,
                       @Param("status") String status,
                       @Param("remark") String remark,
                       @Param("updateTime") LocalDateTime updateTime);
}
