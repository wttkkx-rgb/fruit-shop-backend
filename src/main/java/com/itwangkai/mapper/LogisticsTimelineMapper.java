package com.itwangkai.mapper;

import com.itwangkai.pojo.LogisticsTimeline;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface LogisticsTimelineMapper {

    @Select("select * from logistics_timeline where merchant_id = #{merchantId} " +
            "and shipping_id = #{shippingId} order by event_time")
    List<LogisticsTimeline> listByShippingId(@Param("merchantId") String merchantId,
                                             @Param("shippingId") String shippingId);

    @Insert("insert into logistics_timeline (id, merchant_id, shipping_id, title, description, event_time, created_at) " +
            "values (#{id}, #{merchantId}, #{shippingId}, #{title}, #{description}, #{eventTime}, #{createdAt})")
    void insert(LogisticsTimeline timeline);
}
