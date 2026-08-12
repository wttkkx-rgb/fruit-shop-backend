package com.itwangkai.mapper;

import com.itwangkai.pojo.AiActionProposal;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AiActionProposalMapper {

    @Insert("insert into ai_action_proposal " +
            "(id, merchant_id, session_id, tool_name, args_json, status, operator, created_at) " +
            "values (#{id}, #{merchantId}, #{sessionId}, #{toolName}, #{argsJson}, #{status}, #{operator}, #{createdAt})")
    void insert(AiActionProposal proposal);

    @Select("select * from ai_action_proposal where id = #{id} and merchant_id = #{merchantId}")
    AiActionProposal getById(@Param("merchantId") String merchantId,
                             @Param("id") String id);

    @Select("select * from ai_action_proposal where session_id = #{sessionId} " +
            "and merchant_id = #{merchantId} order by created_at desc")
    List<AiActionProposal> listBySession(@Param("merchantId") String merchantId,
                                         @Param("sessionId") String sessionId);

    @Update("update ai_action_proposal set status = #{status}, result = #{result}, " +
            "executed_at = #{executedAt} where id = #{id} and merchant_id = #{merchantId}")
    void updateResult(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("status") String status,
                      @Param("result") String result,
                      @Param("executedAt") LocalDateTime executedAt);

    @Delete("delete from ai_action_proposal where session_id = #{sessionId} " +
            "and merchant_id = #{merchantId}")
    void deleteBySession(@Param("merchantId") String merchantId,
                         @Param("sessionId") String sessionId);
}
