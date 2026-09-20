package com.itwangkai.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <p>业务主键生成器的回归测试。
 *
 * <p><b>回归背景</b>：原实现把「同一毫秒内」的区分度交给
 * {@code Math.random() * 1000}，两线程同毫秒且随机数相同（1/1000）就生成同一 ID。
 * 已在 {@code AiSessionConcurrentLockTest} 8 线程并发建会话时真实复现：
 * <pre>{@code Duplicate entry 'SESSION1789905100207573' for key 'ai_session.PRIMARY'}</pre>
 * 因为是概率性失败（约 2.7%），很容易被当成偶发抖动放过去。
 *
 * <p>本测试用「大量线程 + 每线程大量 ID」把碰撞概率推到接近必然：
 * 旧实现在这里会稳定失败，修复后必须全绿。
 */
class IdUtilsTest {

    private static final int THREADS = 16;

    /** 每线程生成的数量：16 线程 × 2000 已足以让 1/1000 的碰撞几乎必然出现。 */
    private static final int PER_THREAD = 2000;

    @Test
    @DisplayName("单线程连续生成不得重复")
    void 单线程连续生成不得重复() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 5000; i++) {
            assertTrue(ids.add(IdUtils.next("PRD")),
                    "第 " + i + " 次生成出现重复 ID");
        }
        assertEquals(5000, ids.size());
    }

    @Test
    @DisplayName("多线程并发生成不得重复")
    void 多线程并发生成不得重复() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREADS);

        List<List<String>> buckets = Collections.synchronizedList(new ArrayList<>());

        for (int t = 0; t < THREADS; t++) {
            pool.submit(() -> {
                try {
                    startGate.await();
                    List<String> local = new ArrayList<>(PER_THREAD);
                    for (int i = 0; i < PER_THREAD; i++) {
                        local.add(IdUtils.next("SESSION"));
                    }
                    buckets.add(local);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        startGate.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "并发生成超时");
        pool.shutdownNow();

        int total = THREADS * PER_THREAD;
        Set<String> all = new HashSet<>();
        for (List<String> bucket : buckets) {
            all.addAll(bucket);
        }

        assertEquals(total, all.size(),
                "共生成 " + total + " 个 ID，去重后剩 " + all.size()
                        + "，出现 " + (total - all.size()) + " 个重复");
    }

    /**
     * 格式必须保持「前缀 + 13 位毫秒 + 3 位数字」。
     * 既有数据、前端展示都依赖这个形状，修复不能改变它。
     */
    @Test
    @DisplayName("ID 格式保持 前缀+13位毫秒+3位数字")
    void 格式保持不变() {
        String id = IdUtils.next("PRD");

        assertTrue(id.startsWith("PRD"), "应保留前缀，实际: " + id);
        String digits = id.substring("PRD".length());
        assertEquals(16, digits.length(), "毫秒(13)+序号(3) 应为 16 位，实际: " + digits);
        assertTrue(digits.chars().allMatch(Character::isDigit), "后缀应全为数字，实际: " + digits);

        long millis = Long.parseLong(digits.substring(0, 13));
        // 允许极小的时间偏差，只要求落在合理区间（2020-01-01 之后）
        assertTrue(millis > 1_577_836_800_000L, "时间戳异常: " + millis);
    }

    /**
     * 数字部分必须单调不减：这样按 ID 字符串排序才等价于按创建时间排序。
     * 旧实现用随机后缀做不到这一点（同一毫秒内顺序是随机的），
     * 会让「按 id 排序取最新」这类逻辑偶发取错。
     */
    @Test
    @DisplayName("数字部分单调不减")
    void 数字部分单调不减() {
        long prev = -1L;
        for (int i = 0; i < 3000; i++) {
            String digits = IdUtils.next("PRD").substring(3);
            long value = Long.parseLong(digits);
            assertTrue(value >= prev,
                    "第 " + i + " 次生成的数字部分 " + value + " 小于前一次 " + prev);
            prev = value;
        }
    }
}
