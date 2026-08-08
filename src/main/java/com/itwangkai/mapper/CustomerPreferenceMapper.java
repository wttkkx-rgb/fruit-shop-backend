package com.itwangkai.mapper;

import com.itwangkai.pojo.CustomerPreference;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CustomerPreferenceMapper {

    @Select("select * from customer_preference where merchant_id = #{merchantId} " +
            "and customer_id = #{customerId} order by sort_order, created_at")
    List<CustomerPreference> listByCustomerId(@Param("merchantId") String merchantId,
                                              @Param("customerId") String customerId);

    @Select("<script>" +
            "select * from customer_preference where merchant_id = #{merchantId} " +
            "and customer_id in " +
            "<foreach collection='customerIds' item='cid' open='(' separator=',' close=')'>#{cid}</foreach>" +
            " order by sort_order, created_at" +
            "</script>")
    List<CustomerPreference> listByCustomerIds(@Param("merchantId") String merchantId,
                                               @Param("customerIds") List<String> customerIds);

    @Delete("delete from customer_preference where merchant_id = #{merchantId} " +
            "and customer_id = #{customerId}")
    void deleteByCustomerId(@Param("merchantId") String merchantId,
                            @Param("customerId") String customerId);

    @Insert("insert into customer_preference (id, merchant_id, customer_id, category, sort_order, created_at) " +
            "values (#{id}, #{merchantId}, #{customerId}, #{category}, #{sortOrder}, #{createdAt})")
    void insert(CustomerPreference preference);
}
