package com.itwangkai.mapper;

import com.itwangkai.pojo.StockRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface StockRecordMapper {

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
