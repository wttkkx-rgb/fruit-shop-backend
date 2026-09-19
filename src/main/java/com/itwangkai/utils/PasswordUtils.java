package com.itwangkai.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * 密码摘要工具，与数据库 {@code user} 表保持一致：
 * 每用户独立盐值，摘要 = SHA-256(盐值 + 明文密码)，库内只存盐值与摘要。
 *
 * <p>说明：SHA-256 加盐是本项目既有的方案（见 01_schema.sql 注释），
 * 相比明文已是实质提升，但抗暴力破解弱于 BCrypt / Argon2。
 * 正式对外环境建议按 schema 注释所述升级为 BCrypt。
 */
public final class PasswordUtils {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final int SALT_BYTES = 16;

    private PasswordUtils() {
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
}
