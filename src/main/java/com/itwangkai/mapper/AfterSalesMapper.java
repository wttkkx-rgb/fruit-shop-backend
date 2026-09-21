package com.itwangkai.mapper;

import com.itwangkai.pojo.AfterSales;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AfterSalesMapper {

    @ResultMap("com.itwangkai.mapper.AfterSalesMapper.afterSalesMap")
    @Select("select * from after_sales where merchant_id = #{merchantId} order by created_at desc")
    List<AfterSales> list(String merchantId);

    /**
     * 分页查询售后单，关键字与类型、状态条件下推到 SQL。
     *
     * <p>关键字需要匹配订单号和客户姓名，这两列在 orders 表上，因此用 EXISTS
     * 子查询而不是把全部售后单读进内存再逐条回查订单。
     * 商品名匹配同理，走 order_product 的 EXISTS。
     */
    List<AfterSales> listByFilter(@Param("merchantId") String merchantId,
                                  @Param("keyword") String keyword,
                                  @Param("afterSalesType") String afterSalesType,
                                  @Param("status") String status);

    /** 与 {@link #listByFilter} 同条件的总数。 */
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("keyword") String keyword,
                       @Param("afterSalesType") String afterSalesType,
                       @Param("status") String status);

    /**
     * 售后页顶部统计。processingCount 按原实现口径 = processing + approved。
     */
    Map<String, Object> statisticsByFilter(@Param("merchantId") String merchantId,
                                           @Param("keyword") String keyword,
                                           @Param("afterSalesType") String afterSalesType,
                                           @Param("status") String status);

    /**
     * 批量补齐售后单的订单号 / 客户信息，替代逐条回查 orders。
     */
    List<AfterSales> listByIds(@Param("merchantId") String merchantId,
                               @Param("ids") List<String> ids);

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
