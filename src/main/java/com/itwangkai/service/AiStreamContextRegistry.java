package com.itwangkai.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 流式对话进行中的租户上下文登记表。
 *
 * <p><b>为什么需要它</b>：流式模式下 LangChain4j 的工具执行、完成回调都跑在
 * HTTP 客户端线程上，{@code MerchantContext} 的 ThreadLocal 不会从请求线程
 * 跟过去。而工具（写提案）必须知道 merchantId / userId / aiSessionId 才能
 * 落对租户、落对会话。本表在发起流式调用前登记上下文，工具执行器按
 * memoryId（即会话 ID）取回，回调结束后注销。
 *
 * <p>键是会话 ID 而不是线程——这正是它存在的意义：执行线程不可控，
 * 能拿到的稳定标识只有工具收到的 memoryId。同一会话并发两条流会互相覆盖
 * 上下文，但两条流本来就是同一租户、同一会话，取到哪个上下文语义都一致
 * （提案归属靠 sessionId 判定，两值相同）；会话级并发写本就被 user/ai_session
 * 行锁串行化，这里不再重复加锁。
 */
public final class AiStreamContextRegistry {

    /**
     * 一次流式对话的上下文快照。
     *
     * @param merchantId  租户 ID（请求线程上 MerchantContext 的值）
     * @param operatorName 操作人名称（审计字段用）
     * @param userId      登录用户主键（user 行锁、激活会话定位用）
     * @param sessionId   会话 ID，同时是登记表的键
     * @param proposalId  写工具在执行线程上捕获的提案 ID。用原子引用而不是
     *                    ThreadLocal 回传，因为工具线程与完成回调线程不同
     */
    public record StreamContext(String merchantId, String operatorName, String userId,
                                String sessionId, AtomicReference<String> proposalId) {
    }

    private static final Map<String, StreamContext> ACTIVE = new ConcurrentHashMap<>();

    private AiStreamContextRegistry() {
    }

    public static void register(StreamContext context) {
        ACTIVE.put(context.sessionId(), context);
    }

    /** 取会话对应的上下文；同步调用路径（没有登记）返回 {@code null}。 */
    public static StreamContext get(String sessionId) {
        return sessionId == null ? null : ACTIVE.get(sessionId);
    }

    /** 注销。完成、失败、超时三条路径都要调，做幂等处理。 */
    public static void unregister(String sessionId) {
        if (sessionId != null) {
            ACTIVE.remove(sessionId);
        }
    }
}
