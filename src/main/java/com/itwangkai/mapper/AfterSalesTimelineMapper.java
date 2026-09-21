package com.itwangkai.mapper;

import com.itwangkai.pojo.AfterSalesTimeline;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AfterSalesTimelineMapper {

    @Select("select * from after_sales_timeline where merchant_id = #{merchantId} " +
            "and after_sales_id = #{afterSalesId} order by event_time")
    List<AfterSalesTimeline> listByAfterSalesId(@Param("merchantId") String merchantId,
                                                @Param("afterSalesId") String afterSalesId);

    /**
     * 批量查处理时间线，供售后列表一次性补齐当前页的时间线，替代 N+1 查询。
     */
    List<AfterSalesTimeline> listByAfterSalesIds(@Param("merchantId") String merchantId,
                                                 @Param("afterSalesIds") List<String> afterSalesIds);

    void insert(AfterSalesTimeline timeline);
}
