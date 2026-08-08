package com.itwangkai.mapper;

import com.itwangkai.pojo.CustomerTag;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CustomerTagMapper {

    @Select("select * from customer_tag where merchant_id = #{merchantId} " +
            "and customer_id = #{customerId} order by created_at")
    List<CustomerTag> listByCustomerId(@Param("merchantId") String merchantId,
                                       @Param("customerId") String customerId);

    @Select("<script>" +
            "select * from customer_tag where merchant_id = #{merchantId} " +
            "and customer_id in " +
            "<foreach collection='customerIds' item='cid' open='(' separator=',' close=')'>#{cid}</foreach>" +
            " order by created_at" +
            "</script>")
    List<CustomerTag> listByCustomerIds(@Param("merchantId") String merchantId,
                                        @Param("customerIds") List<String> customerIds);

    @Delete("delete from customer_tag where merchant_id = #{merchantId} " +
            "and customer_id = #{customerId}")
    void deleteByCustomerId(@Param("merchantId") String merchantId,
                            @Param("customerId") String customerId);

    @Insert("insert into customer_tag (id, merchant_id, customer_id, tag_name, created_at) " +
            "values (#{id}, #{merchantId}, #{customerId}, #{tagName}, #{createdAt})")
    void insert(CustomerTag tag);
}
