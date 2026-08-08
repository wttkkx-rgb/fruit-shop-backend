package com.itwangkai.mapper;

import com.itwangkai.pojo.AfterSales;
import com.itwangkai.utils.JsonStringArrayTypeHandler;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AfterSalesMapper {

    @Results(id = "afterSalesMap", value = {
            @Result(column = "evidence_images", property = "evidenceImages",
                    typeHandler = JsonStringArrayTypeHandler.class)
    })
    @Select("select * from after_sales where merchant_id = #{merchantId} order by created_at desc")
    List<AfterSales> list(String merchantId);

    @ResultMap("com.itwangkai.mapper.AfterSalesMapper.afterSalesMap")
    @Select("select * from after_sales where id = #{id} and merchant_id = #{merchantId}")
    AfterSales getById(@Param("merchantId") String merchantId,
                       @Param("id") String id);

    @Update("update after_sales set status = #{status}, merchant_remark = #{merchantRemark}, " +
            "update_time = #{updateTime} where id = #{id} and merchant_id = #{merchantId}")
    void updateStatus(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("status") String status,
                      @Param("merchantRemark") String merchantRemark,
                      @Param("updateTime") LocalDateTime updateTime);
}
