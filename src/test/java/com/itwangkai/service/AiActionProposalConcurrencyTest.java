package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <p>提案「只能执行一次」的并发回归测试。
 *
 * <p><b>回归背景</b>：确认接口原本是
 * 「{@code getById} 无锁读 → 判断 pending → 执行业务动作 → 无条件 update 状态」。
 * 两个并发的确认请求会<b>同时</b>读到 {@code pending}，于是各自把业务动作执行一遍
 * （改两次价、发两次货），再各写一次 {@code executed}。
 * 这类脏数据没有异常日志，只能靠对账发现，属于最难排查的一类。
 *
 * <p><b>修复</b>：
 * <ol>
 *   <li>{@link AiActionProposalMapper#lockById} —— 以 {@code SELECT ... FOR UPDATE}
 *       把整段流程串行化，后到者读到的已是 {@code executed}；</li>
 *   <li>{@link AiActionProposalMapper#updateResultIfPending} —— 带
 *       {@code status = 'pending'} 条件的 UPDATE，作为最后一道防线，
 *       影响行数为 0 即中止。</li>
 * </ol>
 *
 * <p>本测试直接并发调用 Mapper 层，复现真实竞争（不走 HTTP、不依赖大模型）。
 * 数据用随机 ID 并在 {@code @AfterEach} 清理，绝不往共享开发库留脏数据。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "jwt.secret=integration-test-secret-key-at-least-32-bytes-0123456789"
})
class AiActionProposalConcurrencyTest {

    private static final String MERCHANT = "MERCHANT0001";
    private static final int THREADS = 8;

    @Autowired
    private AiActionProposalMapper proposalMapper;

    @Autowired
    private AiSessionMapper aiSessionMapper;

    /** 每次运行都换 ID，避免污染共享库与运行间互相干扰。 */
    private final String sessionId =
            "SESSION_TEST_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();

    private final String proposalId =
            "ACTION_TEST_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();

    @BeforeEach
    void setUp() {
        MerchantContext.set(MERCHANT, "tester", "USR0021");

        AiSession session = new AiSession();
        session.setId(sessionId);
        session.setMerchantId(MERCHANT);
        session.setCreatedByUserId(null);      // 避免外键依赖具体用户
        session.setTitle("提案并发测试会话");
        session.setCreatedAt(LocalDateTime.now());
        session.setUpdateTime(LocalDateTime.now());
        aiSessionMapper.insert(session);

        AiActionProposal proposal = new AiActionProposal();
        proposal.setId(proposalId);
        proposal.setMerchantId(MERCHANT);
        proposal.setSessionId(sessionId);
        proposal.setToolName("update_product_price");
        proposal.setArgsJson("{\"productId\":\"PRD0016\",\"price\":36.0}");
        proposal.setStatus("pending");
        proposal.setOperator("tester");
        proposal.setCreatedAt(LocalDateTime.now());
        proposalMapper.insert(proposal);
    }

    @AfterEach
    void tearDown() {
        try {
            MerchantContext.set(MERCHANT, "tester", "USR0021");
            proposalMapper.deleteBySession(MERCHANT, sessionId);
            aiSessionMapper.deleteById(MERCHANT, sessionId);
        } finally {
            MerchantContext.clear();
        }
    }

    /**
     * 核心回归：8 个线程同时「加锁读 → 条件更新」同一提案，
     * <b>有且只有一个</b>线程能把状态推进到 {@code executed}。
     *
     * <p>修复前（无条件 update）这里会是 8 个线程全部「成功」，
     * 对应现实中业务动作被执行 8 次。
     */
    @Test
    @DisplayName("并发确认同一提案时只能有一个成功")
    void 并发确认同一提案时只能有一个成功() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREADS);

        AtomicInteger executed = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        for (int i = 0; i < THREADS; i++) {
            pool.submit(() -> {
                try {
                    MerchantContext.set(MERCHANT, "tester", "USR0021");
                    startGate.await();

                    // 模拟修复后的确认流程
                    AiActionProposal locked = proposalMapper.lockById(MERCHANT, proposalId);

                    if (locked == null || !"pending".equals(locked.getStatus())) {
                        rejected.incrementAndGet();
                        return;
                    }

                    int affected = proposalMapper.updateResultIfPending(MERCHANT, proposalId,
                            "executed", "{\"price\":36.0}", LocalDateTime.now());

                    if (affected == 1) {
                        executed.incrementAndGet();
                    } else {
                        rejected.incrementAndGet();
                    }
                } catch (Throwable ignored) {
                    // 锁等待超时等异常一律视为被拒绝，不影响断言
                    rejected.incrementAndGet();
                } finally {
                    MerchantContext.clear();
                    done.countDown();
                }
            });
        }

        startGate.countDown();
        boolean finished = done.await(60, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertTrue(finished, "并发任务未在超时时间内完成，疑似仍有锁等待");
        assertEquals(1, executed.get(),
                "有且只能有一个请求成功推进提案状态，实际成功 " + executed.get()
                        + " 个（>1 即为重复执行）");
        assertEquals(THREADS - 1, rejected.get(), "其余请求都应被拒绝");

        AiActionProposal after = proposalMapper.getById(MERCHANT, proposalId);
        assertNotNull(after);
        assertEquals("executed", after.getStatus(), "最终状态应为 executed");
    }

    /**
     * 条件更新的幂等性：同一提案第二次更新必须返回 0 行。
     *
     * <p>这是不需要并发就能验证的确定性行为，作为上方并发用例的补充。
     */
    @Test
    @DisplayName("条件更新对已处理提案返回0行")
    void 条件更新对已处理提案返回0行() {
        int first = proposalMapper.updateResultIfPending(MERCHANT, proposalId,
                "executed", "{\"ok\":true}", LocalDateTime.now());
        int second = proposalMapper.updateResultIfPending(MERCHANT, proposalId,
                "cancelled", null, LocalDateTime.now());

        assertEquals(1, first, "首次更新应命中 pending 行");
        assertEquals(0, second, "已 executed 的提案不应再被改成 cancelled");
        assertEquals("executed", proposalMapper.getById(MERCHANT, proposalId).getStatus(),
                "后续更新不得覆盖既有状态");
    }

    /**
     * 行锁读取必须返回真实记录（SQL 可执行、映射正确）。
     */
    @Test
    @DisplayName("lockById能取到待处理提案")
    void lockById能取到待处理提案() {
        AiActionProposal locked = proposalMapper.lockById(MERCHANT, proposalId);

        assertNotNull(locked);
        assertEquals(proposalId, locked.getId());
        assertEquals("pending", locked.getStatus());
    }
}
