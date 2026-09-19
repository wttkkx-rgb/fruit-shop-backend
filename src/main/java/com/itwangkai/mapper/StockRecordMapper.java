package com.itwangkai.mapper;

import com.itwangkai.pojo.StockRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface StockRecordMapper {

    @Insert("insert into stock_record (id, merchant_id, product_id, product_name, adjustment_type, " +
            "adjustment_label, quantity, before_stock, after_stock, reason, operator_user_id, operator, created_at) " +
            "values (#{id}, #{merchantId}, #{productId}, #{productName}, #{adjustmentType}, " +
            "#{adjustmentLabel}, #{quantity}, #{beforeStock}, #{afterStock}, #{reason}, " +
            "#{operatorUserId}, #{operator}, #{createdAt})")
    void insert(StockRecord record);

    @Select("select * from stock_record where merchant_id = #{merchantId} " +
            "and product_id = #{productId} order by created_at desc")
    List<StockRecord> listByProduct(@Param("merchantId") String merchantId,
                                    @Param("productId") String productId);

    /** 库存变动分页：总数下推到 SQL。 */
    @Select("select count(*) from stock_record where merchant_id = #{merchantId} " +
            "and product_id = #{productId}")
    long countByProduct(@Param("merchantId") String merchantId,
                        @Param("productId") String productId);
}
