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

    /**
     * 通知列表，读/未读筛选与条数限制下推到 SQL。
     *
     * <p>原实现先取全量再 subList，改成 LIMIT 之后数据库只返回展示所需的行。
     */
    @Select("""
            <script>
            select * from notification
            where merchant_id = #{merchantId}
            <if test="read != null">
                and read_flag = #{read}
            </if>
            order by created_at desc
            <if test="limit != null">
                limit #{limit}
            </if>
            </script>
            """)
    List<Notification> listByFilter(@Param("merchantId") String merchantId,
                                    @Param("read") Boolean read,
                                    @Param("limit") Integer limit);

    /** 当前筛选条件下的总数，用于前端分页/展示「共 N 条」。 */
    @Select("""
            <script>
            select count(*) from notification
            where merchant_id = #{merchantId}
            <if test="read != null">
                and read_flag = #{read}
            </if>
            </script>
            """)
    long countByFilter(@Param("merchantId") String merchantId,
                       @Param("read") Boolean read);

    /** 未读数固定统计全量未读，不受列表筛选影响。 */
    @Select("select count(*) from notification where merchant_id = #{merchantId} and read_flag = false")
    long countUnread(String merchantId);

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
