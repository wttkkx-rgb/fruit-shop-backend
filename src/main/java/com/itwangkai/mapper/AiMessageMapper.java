package com.itwangkai.mapper;

import com.itwangkai.pojo.AiMessage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AiMessageMapper {

    @Select("select * from ai_message where merchant_id = #{merchantId} " +
            "and session_id = #{sessionId} order by created_at")
    List<AiMessage> listBySessionId(@Param("merchantId") String merchantId,
                                    @Param("sessionId") String sessionId);

    @Insert("insert into ai_message " +
            "(id, merchant_id, session_id, role, content, action_proposal_id, created_at) " +
            "values (#{id}, #{merchantId}, #{sessionId}, #{role}, #{content}, #{actionProposalId}, #{createdAt})")
    void insert(AiMessage message);

    @Delete("delete from ai_message where merchant_id = #{merchantId} " +
            "and session_id = #{sessionId}")
    void deleteBySessionId(@Param("merchantId") String merchantId,
                           @Param("sessionId") String sessionId);
}
