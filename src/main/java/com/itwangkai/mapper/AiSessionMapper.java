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
