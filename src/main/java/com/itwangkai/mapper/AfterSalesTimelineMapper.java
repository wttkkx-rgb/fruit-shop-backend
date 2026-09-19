package com.itwangkai.mapper;

import com.itwangkai.pojo.AfterSalesTimeline;
import org.apache.ibatis.annotations.Insert;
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
    @Select("""
            <script>
            select * from after_sales_timeline
            where merchant_id = #{merchantId} and after_sales_id in
            <foreach collection="afterSalesIds" item="afterSalesId" open="(" separator="," close=")">
                #{afterSalesId}
            </foreach>
            order by event_time
            </script>
            """)
    List<AfterSalesTimeline> listByAfterSalesIds(@Param("merchantId") String merchantId,
                                                 @Param("afterSalesIds") List<String> afterSalesIds);

    @Insert("insert into after_sales_timeline (id, merchant_id, after_sales_id, status, title, remark, " +
            "operator_user_id, operator, event_time, created_at) " +
            "values (#{id}, #{merchantId}, #{afterSalesId}, #{status}, #{title}, #{remark}, " +
            "#{operatorUserId}, #{operator}, #{eventTime}, #{createdAt})")
    void insert(AfterSalesTimeline timeline);
}
