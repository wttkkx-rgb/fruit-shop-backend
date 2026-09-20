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

    /**
     * 以排他锁读取提案，用于「确认执行」这类<b>必须只执行一次</b>的操作。
     *
     * <p><b>为什么不能用 {@link #getById}</b>：确认接口的流程是
     * 「读状态 → 判断是否 pending → 执行业务动作 → 改成 executed」。
     * 若读的时候不加锁，两个并发的确认请求会<b>同时</b>读到 {@code pending}，
     * 于是一起去执行业务动作（例如把商品价格改两次、发两次货），
     * 再把状态各写一次 {@code executed} —— 典型的<b>重复执行</b>。
     *
     * <p>加 {@code FOR UPDATE} 后，第二个事务会阻塞到第一个提交，
     * 此时它读到的状态已是 {@code executed}，{@code requirePending}
     * 会正常抛出「提案已处理」。
     */
    @Select("select * from ai_action_proposal where id = #{id} and merchant_id = #{merchantId} for update")
    AiActionProposal lockById(@Param("merchantId") String merchantId,
                              @Param("id") String id);

    @Select("select * from ai_action_proposal where session_id = #{sessionId} " +
            "and merchant_id = #{merchantId} order by created_at desc")
    List<AiActionProposal> listBySession(@Param("merchantId") String merchantId,
                                         @Param("sessionId") String sessionId);

    /**
     * 仅在状态仍为 {@code pending} 时更新提案结果。
     *
     * <p>这是状态流转的<b>最后一道防线</b>：即便上层的行锁因某种原因失效
     * （例如将来有人绕过 {@link #lockById}），这条带条件的 UPDATE 也只会
     * 有一个事务拿到 {@code affected = 1}，另一个拿到 0 并据此中止。
     *
     * <p>confirm 与 cancel 都必须走这里。否则二者并发时，
     * 后到的 {@code updateResult} 会把先到的结果<b>覆盖</b>
     * （例如已 {@code executed} 的提案又被写成 {@code cancelled}），
     * 但业务动作已经真的执行过了 —— 状态与事实不符是最难排查的一类脏数据。
     *
     * @param status 目标状态，{@code executed} 或 {@code cancelled}
     * @return 受影响行数，1 表示本次成功占用了该提案，0 表示已被别人处理
     */
    @Update("update ai_action_proposal set status = #{status}, result = #{result}, " +
            "executed_at = #{executedAt} " +
            "where id = #{id} and merchant_id = #{merchantId} and status = 'pending'")
    int updateResultIfPending(@Param("merchantId") String merchantId,
                              @Param("id") String id,
                              @Param("status") String status,
                              @Param("result") String result,
                              @Param("executedAt") LocalDateTime executedAt);

    @Delete("delete from ai_action_proposal where session_id = #{sessionId} " +
            "and merchant_id = #{merchantId}")
    void deleteBySession(@Param("merchantId") String merchantId,
                         @Param("sessionId") String sessionId);
}
