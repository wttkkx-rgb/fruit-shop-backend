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

    /**
     * 写入一条通知。
     *
     * <p>这张表原来<b>只有读没有写</b>：25 行全是种子数据，运行期没有任何
     * insert 路径，于是「新订单 / 低库存 / 新售后」这些提醒永远不会产生，
     * 顶栏铃铛看到的永远是初始化时的那批历史数据。
     */
    void insert(Notification notification);

    @Select("select * from notification where merchant_id = #{merchantId} order by created_at desc")
    List<Notification> list(String merchantId);

    /**
     * 通知列表，读/未读筛选与条数限制下推到 SQL。
     *
     * <p>原实现先取全量再 subList，改成 LIMIT 之后数据库只返回展示所需的行。
     */
    List<Notification> listByFilter(@Param("merchantId") String merchantId,
                                    @Param("read") Boolean read,
                                    @Param("limit") Integer limit);

    /** 当前筛选条件下的总数，用于前端分页/展示「共 N 条」。 */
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
