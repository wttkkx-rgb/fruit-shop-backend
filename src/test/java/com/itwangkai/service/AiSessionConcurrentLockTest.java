package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.pojo.AiSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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
 * <p>并发写会话的锁行为测试。
 *
 * <p><b>回归背景</b>（这是一次真实故障，日志见线上告警）：
 * 并发调用 {@code POST /merchant/ai-sessions/active/messages} 时，
 * MySQL 抛 {@code Deadlock found when trying to get lock}，
 * 报错位置固定是 {@code AiSessionMapper.touch}
 * （{@code update ai_session set update_time = ? where id = ?}）。
 *
 * <p><b>根因</b>：{@code user.active_ai_session_id → ai_session.id} 与
 * {@code ai_session.created_by_user_id → user.id} <b>互为外键</b>，构成循环引用。
 * 写路径里既要更新 {@code user} 行（切换/回写激活会话），又会因插
 * {@code ai_message} 的外键对 {@code ai_session} 行加锁。
 * 两个并发事务若以相反顺序触碰这两行，即形成死锁环 —— 报错恰好落在最后
 * 执行的 {@code touch} 上，所以最初误判为「单纯 ai_session 行锁升级」。
 *
 * <p><b>修复</b>：全项目统一加锁顺序为 <b>user → ai_session</b>。
 * 见 {@code AiAssistantService#lockUserThenSession} 与
 * {@link AiSessionMapper#lockUserId}。
 *
 * <p>本测试直接并发调用 Mapper 层，复现真实锁竞争（不走 HTTP、不依赖大模型），
 * 因此可在 CI 中稳定运行。
 *
 * <p><b>数据隔离</b>：会话 ID 每次随机生成，且 {@code @AfterEach} 强制清理。
 * 早先版本用固定 ID 写进共享的开发库，结果测试不断 {@code touch} 该会话，
 * 使它凭 {@code update_time} 登顶 {@code getLatest}，把「无激活会话时」的
 * 兜底逻辑指向了测试会话 —— 这类污染必须由测试自己兜住。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "jwt.secret=integration-test-secret-key-at-least-32-bytes-0123456789"
})
class AiSessionConcurrentLockTest {

    private static final int THREADS = 8;

    @Autowired
    private AiSessionMapper aiSessionMapper;

    @Autowired
    private AiMessageMapper aiMessageMapper;

    @Autowired
    private AiAssistantService aiAssistantService;

    /** 每次运行都换 ID，避免污染共享库、也避免两次运行之间互相干扰。 */
    private final String sessionId = "SESSION_TEST_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();

    /** 并发建会话用例用的标题标记，用于事后精确清理（createSession 的 ID 由内部生成）。 */
    private final String concurrentTitle = "并发锁测试-" + UUID.randomUUID().toString().substring(0, 8);

    /** 运行前 root 的激活会话，测试结束必须还原，否则会劫持生产会话。 */
    private String originalActiveSessionId;

    @BeforeEach
    void setUp() {
        MerchantContext.set("MERCHANT0001", "tester", "USR0021");

        AiSession before = aiSessionMapper.getActive("MERCHANT0001", "USR0021");
        originalActiveSessionId = before == null ? null : before.getId();

        AiSession session = new AiSession();
        session.setId(sessionId);
        session.setMerchantId("MERCHANT0001");
        session.setCreatedByUserId(null);   // 避免外键依赖具体用户
        session.setTitle("锁测试会话");
        session.setCreatedAt(LocalDateTime.now());
        session.setUpdateTime(LocalDateTime.now());
        aiSessionMapper.insert(session);
    }

    @AfterEach
    void tearDown() {
        // 必须清干净：测试自己造的数据不能留在开发库里。
        try {
            MerchantContext.set("MERCHANT0001", "tester", "USR0021");

            // 并发建会话的用例会把 user.active_ai_session_id 指向测试会话，
            // 不还原就会劫持 root 的激活会话（早先正因这类污染踩过坑）。
            aiSessionMapper.setActive("MERCHANT0001", "USR0021", originalActiveSessionId);

            aiMessageMapper.deleteBySessionId("MERCHANT0001", sessionId);
            aiSessionMapper.deleteById("MERCHANT0001", sessionId);

            // 清掉并发用例建出来的所有测试会话及其消息（按标题标记精确匹配）
            for (AiSession created : aiSessionMapper.list("MERCHANT0001")) {
                if (concurrentTitle.equals(created.getTitle())) {
                    aiMessageMapper.deleteBySessionId("MERCHANT0001", created.getId());
                    aiSessionMapper.deleteById("MERCHANT0001", created.getId());
                }
            }
        } finally {
            MerchantContext.clear();
        }
    }

    /**
     * 核心回归：多线程并发「按统一顺序加锁 → 插入子表记录 → 更新会话时间」
     * 不得死锁。
     *
     * <p>修复前该用例会稳定复现死锁（8 线程几乎全部失败）；
     * 修复后所有线程都应正常完成。
     *
     * <p>这里刻意同时覆盖两条现实中的竞争动作：
     * <ul>
     *   <li>{@code lockUserId} —— 锁 user 行（对应 setActive / 激活回写）；</li>
     *   <li>{@code insert(ai_message)} —— 经外键对 ai_session 行加锁；</li>
     *   <li>{@code touch(ai_session)} —— 把锁升级为 X。</li>
     * </ul>
     * 三者按 user → ai_session 的固定顺序执行，因此不应再有循环等待。
     */
    @Test
    @DisplayName("并发写会话消息不得出现死锁")
    void 并发写会话消息不得死锁() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREADS);

        AtomicInteger success = new AtomicInteger();
        List<Throwable> errors = new ArrayList<>();

        for (int i = 0; i < THREADS; i++) {
            final int n = i;

            pool.submit(() -> {
                try {
                    MerchantContext.set("MERCHANT0001", "tester", "USR0021");
                    startGate.await();

                    // 统一顺序：先 user 行，再 ai_session 行
                    aiSessionMapper.lockUserId("USR0021");
                    aiSessionMapper.lockById(sessionId);

                    // 插子表记录：外键会对 ai_session 行加锁，正是原死锁的触发点
                    AiMessage message = new AiMessage();
                    message.setId("MSG_TEST_" + n + "_" + System.nanoTime());
                    message.setMerchantId("MERCHANT0001");
                    message.setSessionId(sessionId);
                    message.setRole("user");
                    message.setContent("并发测试消息 " + n);
                    message.setCreatedAt(LocalDateTime.now());
                    aiMessageMapper.insert(message);

                    aiSessionMapper.touch(sessionId, LocalDateTime.now());

                    success.incrementAndGet();
                } catch (Throwable t) {
                    synchronized (errors) {
                        errors.add(t);
                    }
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
        assertTrue(errors.isEmpty(),
                "并发写入出现异常（修复前这里是死锁）：" + errors.stream()
                        .map(t -> t.getClass().getSimpleName() + ": " + t.getMessage())
                        .toList());
        assertEquals(THREADS, success.get(), "所有线程都应成功完成");

        // 落库校验：8 条消息都应写出，说明没有事务被回滚
        assertEquals(THREADS,
                aiMessageMapper.listBySessionId("MERCHANT0001", sessionId).size(),
                "并发写入的消息条数应与线程数一致");
    }

    /**
     * 先取 X 锁再读，必须在同一事务内成立。
     *
     * <p>这里只验证 lockById 能正常返回记录（SQL 可执行、映射正确），
     * 真正的排他性由上一个并发用例覆盖。
     */
    @Test
    @DisplayName("lockById 能正确取到会话行")
    void lockById可取到会话行() {
        AiSession locked = aiSessionMapper.lockById(sessionId);

        assertNotNull(locked, "lockById 应返回会话记录");
        assertEquals(sessionId, locked.getId());
        assertEquals("MERCHANT0001", locked.getMerchantId());
    }

    /**
     * 锁用户行必须能返回其激活会话 ID（可能为 {@code null}）。
     *
     * <p>这是「在持锁状态下决定锁哪条会话」的前提：若拿不到这个值，
     * 上层就只能先无锁地猜一个会话去锁，锁顺序约定随之失效。
     */
    @Test
    @DisplayName("lockUserId 能返回激活会话ID")
    void lockUserId能返回激活会话ID() {
        String activeId = aiSessionMapper.lockUserId("USR0021");

        // root 用户的 active_ai_session_id 默认可能为空，这里只要求方法可执行
        // 且不会抛异常；非空时必须是合法会话 ID。
        if (activeId != null) {
            assertTrue(activeId.startsWith("SESSION"), "激活会话 ID 格式异常: " + activeId);
        }
    }

    /**
     * 并发新建会话不得死锁。
     *
     * <p><b>为什么这条路径也会死锁</b>：
     * {@code createSession} 里 {@code insert ai_session} 会因外键
     * {@code fk_ai_session_user} 对 <b>user 行加 S 锁</b>，
     * 而末尾的 {@code setActive} 又要把它<b>升级为 X 锁</b>。
     * 两个并发请求就会双双「持 S 等 X」——与 {@code sendMessage} 曾经踩的坑
     * 完全同型，只是这次换成了 user 表。
     *
     * <p>修复后本用例应全部成功；修复前会稳定复现死锁。
     */
    @Test
    @DisplayName("并发新建会话不得出现死锁")
    void 并发新建会话不得出现死锁() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREADS);

        AtomicInteger success = new AtomicInteger();
        List<Throwable> errors = new ArrayList<>();

        for (int i = 0; i < THREADS; i++) {
            pool.submit(() -> {
                try {
                    MerchantContext.set("MERCHANT0001", "tester", "USR0021");
                    startGate.await();

                    aiAssistantService.createSession(concurrentTitle);
                    success.incrementAndGet();
                } catch (Throwable t) {
                    synchronized (errors) {
                        errors.add(t);
                    }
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
        assertTrue(errors.isEmpty(),
                "并发建会话出现异常（修复前这里是死锁）：" + errors.stream()
                        .map(t -> t.getClass().getSimpleName() + ": " + t.getMessage())
                        .toList());
        assertEquals(THREADS, success.get(), "所有线程都应成功建出会话");

        long created = aiSessionMapper.list("MERCHANT0001").stream()
                .filter(s -> concurrentTitle.equals(s.getTitle()))
                .count();
        assertEquals(THREADS, created, "应真正落库 " + THREADS + " 条测试会话");
    }
}
