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

    /**
     * 批量查物流轨迹，供发货列表一次性补齐当前页所有订单的轨迹，替代 N+1 查询。
     */
    @Select("""
            <script>
            select * from logistics_timeline
            where merchant_id = #{merchantId} and shipping_id in
            <foreach collection="shippingIds" item="shippingId" open="(" separator="," close=")">
                #{shippingId}
            </foreach>
            order by event_time
            </script>
            """)
    List<LogisticsTimeline> listByShippingIds(@Param("merchantId") String merchantId,
                                              @Param("shippingIds") List<String> shippingIds);

    @Insert("insert into logistics_timeline (id, merchant_id, shipping_id, title, description, event_time, created_at) " +
            "values (#{id}, #{merchantId}, #{shippingId}, #{title}, #{description}, #{eventTime}, #{createdAt})")
    void insert(LogisticsTimeline timeline);
}
