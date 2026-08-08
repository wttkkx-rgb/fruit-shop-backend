package com.itwangkai.mapper;

import com.itwangkai.pojo.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface NotificationMapper {

    @Select("select * from notification where merchant_id = #{merchantId} order by created_at desc")
    List<Notification> list(String merchantId);

    @Select("select * from notification where id = #{id} and merchant_id = #{merchantId}")
    Notification getById(@Param("merchantId") String merchantId,
                         @Param("id") String id);

    @Update("update notification set read_flag = true, read_at = #{readAt} " +
            "where id = #{id} and merchant_id = #{merchantId}")
    void markRead(@Param("merchantId") String merchantId,
                  @Param("id") String id,
                  @Param("readAt") LocalDateTime readAt);

    @Update("update notification set read_flag = true, read_at = #{readAt} " +
            "where merchant_id = #{merchantId} and read_flag = false")
    void markAllRead(@Param("merchantId") String merchantId,
                     @Param("readAt") LocalDateTime readAt);
}
