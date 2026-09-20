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

    /**
     * 以排他锁（X 锁）读取会话行。
     *
     * <p><b>它解决什么</b>：{@code ai_message} 上有外键
     * {@code fk_ai_message_session(session_id → ai_session.id)}，InnoDB 在插入
     * 子表记录时会自动对父表对应行加 <b>S 锁</b>；若后续又要 {@code update ai_session}
     * （{@link #touch} / {@link #updateTitle}）就需要 X 锁。同一事务内
     * 「先拿 S 再想升 X」在并发下会与其它事务形成循环等待，触发
     * {@code Deadlock found when trying to get lock}。
     *
     * <p>在事务里<b>先</b>用 {@code SELECT ... FOR UPDATE} 拿到 X 锁，就把
     * 「S → X 升级」变成「一开始就是 X」，后到者直接排队。
     *
     * <p><b>但它不解决全部问题</b>：{@code ai_session.created_by_user_id} 与
     * {@code user.active_ai_session_id} 互为外键，构成循环。若某条写路径还要
     * 更新 {@code user} 行（例如切换激活会话），则 {@code user} 行也必须纳入
     * 同一套加锁顺序，否则「user ↔ ai_session」之间仍会死锁。
     * 见 {@link #lockUserId} 与 {@code AiAssistantService#lockSessionAndUser}。
     */
    @Select("select * from ai_session where id = #{id} for update")
    AiSession lockById(@Param("id") String id);

    /**
     * 以排他锁（X 锁）读取用户行，并返回其当前激活会话 ID。
     *
     * <p><b>为什么必须锁 user 行</b>：{@code user.active_ai_session_id} 与
     * {@code ai_session.created_by_user_id} 互为外键（循环引用）。并发会话写路径中，
     * 一个事务会 {@code update user set active_ai_session_id ...}（对 user 行加 X 锁），
     * 另一个事务会因插 {@code ai_message} 的外键对 {@code ai_session} 行加锁；
     * 两者顺序相反时即构成死锁环。
     *
     * <p><b>加锁顺序约定</b>：全项目统一为 <b>user → ai_session</b>
     * （即先 {@code lockUserId}，再 {@link #lockById}）。任何新增的会话写路径
     * 都必须遵守，否则死锁会以「另一条 SQL 报错」的形式换个地方冒出来。
     *
     * <p>返回值是该用户当前的 {@code active_ai_session_id}（可能为 null），
     * 用于在持锁状态下<b>决策</b>目标会话，避免「先读后锁」造成的竞态
     * ——即按 update_time 兜底选出会话 A，加锁前它却被别的请求改成 B。
     */
    @Select("select active_ai_session_id from `user` where id = #{userId} for update")
    String lockUserId(@Param("userId") String userId);

    @Delete("delete from ai_session where id = #{id} and merchant_id = #{merchantId}")
    void deleteById(@Param("merchantId") String merchantId,
                    @Param("id") String id);
}
