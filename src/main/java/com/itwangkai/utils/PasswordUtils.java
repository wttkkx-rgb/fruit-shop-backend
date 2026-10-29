package com.itwangkai.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 密码摘要工具。
 *
 * <p><b>当前方案：BCrypt</b>。新写入的密码一律用 {@link #bcrypt(String)} 生成
 * 自带随机盐的 BCrypt 哈希（60 字符，落在 {@code password_hash CHAR(64)} 内），
 * {@code password_salt} 列存空串（列本身 NOT NULL）。BCrypt 自适应可调代价因子，
 * 抗暴力破解显著优于固定轮数的 SHA-256。
 *
 * <p><b>历史数据兼容</b>：存量密码是「每用户独立盐 + SHA-256(盐 + 明文)」，
 * 无法逆向升级。迁移策略是<b>登录时透明升级</b>——{@code EmpServiceImpl.login}
 * 先按旧算法校验，通过后立刻用 BCrypt 重写摘要并清空盐值。
 * 新旧两条路径靠 {@code password_hash} 是否以 {@code $2} 开头区分（BCrypt 哈希的
 * 标准前缀），无需额外的算法标识列。
 *
 * <p>历史方案说明（保留给仍在 SHA-256 校验路径上的存量账号）：
 * 摘要 = SHA-256(盐值 + 明文密码)，相比明文已是实质提升，但抗暴力破解弱于
 * BCrypt / Argon2，故仅在迁移完成前保留。
 */
public final class PasswordUtils {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final int SALT_BYTES = 16;

    /**
     * BCrypt 代价因子。10 是常规默认值；登录路径每提高 1 档，耗时翻倍。
     * 服务器资源充裕时可调到 12，但会拉长登录与重置密码的响应时间。
     */
    private static final int BCRYPT_STRENGTH = 10;

    private static final BCryptPasswordEncoder BCRYPT_ENCODER =
            new BCryptPasswordEncoder(BCRYPT_STRENGTH);

    /** BCrypt 哈希的标准前缀（$2a / $2b / $2y 等），用作新旧算法的判别依据。 */
    private static final String BCRYPT_PREFIX = "$2";

    /**
     * 临时密码字符集：去掉了容易看错的 I / l / O / o / 0 / 1。
     *
     * <p>管理员要把这串密码念给员工或者发微信，混进易混字符后
     * 「0 还是 O」这种歧义会直接变成一次无效的登录尝试。
     */
    private static final char[] TEMPORARY_PASSWORD_ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789".toCharArray();

    /** 临时密码长度，落在 {@code EmpServiceImpl} 的 6~64 位校验区间内。 */
    private static final int TEMPORARY_PASSWORD_LENGTH = 12;

    private PasswordUtils() {
    }

    /**
     * 生成一次性临时密码。
     *
     * <p>替代原先写死在前端的 {@code '123456'}：固定默认密码意味着
     * 任何知道这个约定的人都能登录刚被重置的账号。
     *
     * <p>用 {@link SecureRandom} 而不是 {@code Math.random()}：
     * 后者是可预测的伪随机序列，密码场景下等于没有随机。
     */
    public static String generateTemporaryPassword() {
        StringBuilder builder = new StringBuilder(TEMPORARY_PASSWORD_LENGTH);

        for (int i = 0; i < TEMPORARY_PASSWORD_LENGTH; i++) {
            builder.append(TEMPORARY_PASSWORD_ALPHABET[
                    SECURE_RANDOM.nextInt(TEMPORARY_PASSWORD_ALPHABET.length)]);
        }

        return builder.toString();
    }

    /** 生成 32 位十六进制盐值，与 schema 中 CHAR(32) 对应。 */
    public static String generateSalt() {
        byte[] salt = new byte[SALT_BYTES];
        SECURE_RANDOM.nextBytes(salt);

        return HexFormat.of().formatHex(salt);
    }

    /** 计算 SHA-256(盐值 + 明文密码) 的十六进制摘要，与 MySQL SHA2(...,256) 等价。 */
    public static String hash(String salt, String rawPassword) {
        if (salt == null || rawPassword == null) {
            throw new IllegalArgumentException("盐值与密码不能为空");
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(
                    (salt + rawPassword).getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", e);
        }
    }

    /**
     * 用 BCrypt 摘要密码，供新写入路径使用（注册、新增员工、改密、重置密码）。
     *
     * <p>返回的哈希自带随机盐，无需再调 {@link #generateSalt()}；
     * 对应的 {@code password_salt} 列请写空串（列 NOT NULL）。
     */
    public static String bcrypt(String rawPassword) {
        if (rawPassword == null) {
            throw new IllegalArgumentException("密码不能为空");
        }

        return BCRYPT_ENCODER.encode(rawPassword);
    }

    /** 判断库内摘要是否为 BCrypt 格式（{@code $2} 前缀），用作新旧算法的判别。 */
    public static boolean isBcrypt(String storedHash) {
        return storedHash != null && storedHash.startsWith(BCRYPT_PREFIX);
    }

    /** BCrypt 校验。非 BCrypt 格式的摘要一律返回 {@code false}，交给旧算法路径。 */
    public static boolean matchesBcrypt(String rawPassword, String storedHash) {
        if (rawPassword == null || !isBcrypt(storedHash)) {
            return false;
        }

        return BCRYPT_ENCODER.matches(rawPassword, storedHash);
    }

    /**
     * 旧 SHA-256(盐值 + 明文) 校验，仅供存量账号在登录迁移路径上使用。
     *
     * <p>用 {@link MessageDigest#isEqual} 做常量时间比较，避免逐字节提前短路
     * 泄露时序信息（bcrypt 内部已是常量时间，这里对齐同等水位）。
     */
    public static boolean matchesLegacy(String rawPassword, String salt, String storedHash) {
        if (rawPassword == null || salt == null || storedHash == null) {
            return false;
        }

        byte[] expected = HexFormat.of().parseHex(hash(salt, rawPassword));
        byte[] actual;

        try {
            actual = HexFormat.of().parseHex(storedHash);
        } catch (IllegalArgumentException e) {
            // 库内摘要不是合法十六进制（脏数据），按不匹配处理而不是抛异常炸登录
            return false;
        }

        return MessageDigest.isEqual(expected, actual);
    }
}
