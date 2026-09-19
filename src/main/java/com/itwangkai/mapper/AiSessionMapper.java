package com.itwangkai.mapper;

import com.itwangkai.pojo.AiSession;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AiSessionMapper {

    @Select("select * from ai_session where merchant_id = #{merchantId} order by update_time desc")
    List<AiSession> list(String merchantId);

    /**
     * 取当前激活会话。
     *
     * <p>{@code user.active_ai_session_id} 是表结构里正式定义的「当前激活会话」字段，
     * 原实现只按 update_time 取最新一条，切换会话时并不真正改变激活目标，
     * 这里按 schema 约定从 user 表读取，并在为空时回退到最新会话。
     */
    @Select("select s.* from ai_session s " +
            "join `user` u on u.active_ai_session_id = s.id " +
            "where s.merchant_id = #{merchantId} and u.id = #{userId} " +
            "and u.merchant_id = #{merchantId}")
    AiSession getActive(@Param("merchantId") String merchantId,
                        @Param("userId") String userId);

    /** 无激活会话时的兜底：取该商家最新创建的会话。 */
    @Select("select * from ai_session where merchant_id = #{merchantId} " +
            "order by update_time desc limit 1")
    AiSession getLatest(String merchantId);

    /** 切换当前用户的激活会话，前置校验会话属于同一商家。 */
    @Update("update `user` set active_ai_session_id = #{sessionId}, update_time = now() " +
            "where id = #{userId} and merchant_id = #{merchantId}")
    void setActive(@Param("merchantId") String merchantId,
                   @Param("userId") String userId,
                   @Param("sessionId") String sessionId);

    @Select("select * from ai_session where id = #{id} and merchant_id = #{merchantId}")
    AiSession getById(@Param("merchantId") String merchantId,
                      @Param("id") String id);

    @Insert("insert into ai_session (id, merchant_id, created_by_user_id, title, created_at, update_time) " +
            "values (#{id}, #{merchantId}, #{createdByUserId}, #{title}, #{createdAt}, #{updateTime})")
    void insert(AiSession session);

    @Update("update ai_session set title = #{title}, update_time = #{updateTime} where id = #{id}")
    void updateTitle(@Param("id") String id,
                     @Param("title") String title,
                     @Param("updateTime") LocalDateTime updateTime);

    @Update("update ai_session set update_time = #{updateTime} where id = #{id}")
    void touch(@Param("id") String id,
               @Param("updateTime") LocalDateTime updateTime);

    @Delete("delete from ai_session where id = #{id} and merchant_id = #{merchantId}")
    void deleteById(@Param("merchantId") String merchantId,
                    @Param("id") String id);
}
