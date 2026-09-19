package com.itwangkai.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordUtilsTest {

    @Test
    void 盐值为32位十六进制() {
        String salt = PasswordUtils.generateSalt();

        assertEquals(32, salt.length());
        assertTrue(salt.matches("[0-9a-f]{32}"), salt);
    }

    @Test
    void 每次生成盐值不同() {
        assertNotEquals(PasswordUtils.generateSalt(), PasswordUtils.generateSalt());
    }

    @Test
    void 摘要为64位十六进制() {
        String hash = PasswordUtils.hash("abc123", "Fruit@012026");

        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"), hash);
    }

    @Test
    void 相同盐值与密码得到相同摘要() {
        String salt = PasswordUtils.generateSalt();

        assertEquals(
                PasswordUtils.hash(salt, "Fruit@012026"),
                PasswordUtils.hash(salt, "Fruit@012026"));
    }

    @Test
    void 不同密码得到不同摘要() {
        String salt = PasswordUtils.generateSalt();

        assertNotEquals(
                PasswordUtils.hash(salt, "Fruit@012026"),
                PasswordUtils.hash(salt, "Fruit@022026"));
    }

    @Test
    void 盐值不同使相同密码摘要不同() {
        assertNotEquals(
                PasswordUtils.hash(PasswordUtils.generateSalt(), "same-password"),
                PasswordUtils.hash(PasswordUtils.generateSalt(), "same-password"));
    }

    /**
     * 与 02_seed_data.sql 中种子用户的算法保持一致：
     * salt = MD5('fruit-user-salt-01')，hash = SHA2(CONCAT(salt, 'Fruit@012026'), 256)
     */
    @Test
    void 与数据库种子算法计算结果一致() throws Exception {
        String salt = md5Hex("fruit-user-salt-01");

        String expected = sha256Hex(salt + "Fruit@012026");
        String actual = PasswordUtils.hash(salt, "Fruit@012026");

        assertEquals(expected, actual);
    }

    @Test
    void 空参数抛异常() {
        assertThrows(IllegalArgumentException.class,
                () -> PasswordUtils.hash(null, "password"));
        assertThrows(IllegalArgumentException.class,
                () -> PasswordUtils.hash("salt", null));
    }

    private static String md5Hex(String input) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("MD5");

        return java.util.HexFormat.of().formatHex(
                digest.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static String sha256Hex(String input) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");

        return java.util.HexFormat.of().formatHex(
                digest.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
