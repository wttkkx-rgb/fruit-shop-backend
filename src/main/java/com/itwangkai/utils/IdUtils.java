package com.itwangkai.utils;

/**
 * <p>业务主键生成器：{@code 前缀 + 13 位毫秒时间戳 + 3 位序号}，例如
 * {@code PRD1789905100207}。
 *
 * <p><b>为什么不能用随机数做后缀</b>：原实现是
 * <pre>{@code prefix + System.currentTimeMillis() + String.format("%03d", (int) (Math.random() * 1000))}</pre>
 * 并发下会生成<b>重复 ID</b>：同一毫秒内两个线程只要随机数相同（概率 1/1000）就撞车，
 * 插入直接抛 {@code DuplicateKeyException}。
 *
 * <p>这已实际复现：{@code AiSessionConcurrentLockTest} 8 线程并发建会话时抛出
 * <pre>{@code Duplicate entry 'SESSION1789905100207573' for key 'ai_session.PRIMARY'}</pre>
 * 该用例本意是验证「并发不死锁」，结果被 ID 撞车打断。8 线程同毫秒的碰撞概率约
 * <b>2.7%/次</b>（C(8,2)=28 对，每对 1/1000），是<b>概率性失败</b>，
 * 极易被当作偶发抖动忽略掉。
 *
 * <p>影响面覆盖全项目主键：商品 {@code PRD}、用户 {@code USR}、会话 {@code SESSION}、
 * 消息 {@code MSG}、发货单 {@code SHP}、库存流水 {@code SR}、提案 {@code ACTION} 等
 * （见各 Service 对 {@code IdUtils.next} 的调用）。只要存在并发写入或循环内批量创建，
 * 就有同样风险，而失败信息只会表现为「主键冲突」，很难反推到 ID 生成器。
 *
 * <p><b>修复方式</b>：不再用随机数，改为<b>同一毫秒内自增的序号</b>，
 * 从根上消除碰撞；跨毫秒自然归零。同一毫秒超过 1000 个 ID 时把时间戳顺延 1 毫秒，
 * 保证既不重复也不回退。
 *
 * <p><b>兼容性</b>：格式与长度不变（前缀 + 13 位毫秒 + 3 位数字），
 * 既有数据与前端展示逻辑不受影响；且同一毫秒内的序号单调递增，
 * 相比原来的随机后缀，按 ID 排序的结果更接近真实创建顺序。
 *
 * <p><b>注意</b>：本实现只保证<b>单个 JVM 内</b>唯一。若将来多实例部署，
 * 需换成分片 ID（如雪花算法）或交给数据库生成。
 */
public final class IdUtils {

    /** 上一次发放的时间戳，用于判断是否仍在同一毫秒内。 */
    private static long lastMillis;

    /** 当前毫秒内已发放的序号，从 0 开始。 */
    private static int sequence;

    private IdUtils() {
    }

    /**
     * 生成一个业务主键，线程安全且在同一 JVM 内不重复。
     *
     * @param prefix 业务前缀，如 {@code "PRD"}、{@code "SESSION"}
     * @return 形如 {@code PRD1789905100207} 的 ID
     */
    public static synchronized String next(String prefix) {
        long now = System.currentTimeMillis();

        if (now > lastMillis) {
            // 进入新的一毫秒，序号归零
            lastMillis = now;
            sequence = 0;
        } else {
            // 同一毫秒（或系统时钟回拨）—— 沿用上一个时间戳并递增序号，
            // 这样既不会重复，也不会产生比已发放值更小的时间戳。
            now = lastMillis;
            if (++sequence > 999) {
                // 同一毫秒已发满 1000 个，把时间戳顺延 1 毫秒继续
                lastMillis = ++now;
                sequence = 0;
            }
        }

        return prefix + now + String.format("%03d", sequence);
    }
}
