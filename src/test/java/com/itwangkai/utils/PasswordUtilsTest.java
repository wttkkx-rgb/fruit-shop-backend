package com.itwangkai.utils;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    // ------------------------------------------------------------------
    // 临时密码（2026-10-22 替代前端写死的 '123456'）
    // ------------------------------------------------------------------

    @Test
    void 临时密码长度为12位() {
        assertEquals(12, PasswordUtils.generateTemporaryPassword().length());
    }

    @Test
    void 临时密码不含易混字符() {
        // 管理员要把这串念给员工或发微信，0/O、1/l/I 这类歧义会直接
        // 变成一次「密码不对」的无效沟通。
        for (int i = 0; i < 200; i++) {
            String password = PasswordUtils.generateTemporaryPassword();

            assertFalse(password.matches(".*[0O1lI].*"), "出现易混字符：" + password);
            assertTrue(password.matches("[A-Za-z2-9]+"), "出现字符集外的字符：" + password);
        }
    }

    @Test
    void 临时密码每次都不同() {
        Set<String> seen = new HashSet<>();

        for (int i = 0; i < 500; i++) {
            assertTrue(seen.add(PasswordUtils.generateTemporaryPassword()),
                    "第 " + (i + 1) + " 次出现重复，随机源不合格");
        }
    }

    @Test
    void 临时密码不是旧的固定默认值() {
        for (int i = 0; i < 50; i++) {
            assertNotEquals("123456", PasswordUtils.generateTemporaryPassword());
        }
    }

    @Test
    void bcrypt摘要可校验且每次带不同随机盐() {
        String raw = "Fruit@2026";

        String first = PasswordUtils.bcrypt(raw);
        String second = PasswordUtils.bcrypt(raw);

        assertTrue(PasswordUtils.isBcrypt(first), "BCrypt 哈希应以 $2 开头");
        assertEquals(60, first.length(), "标准 BCrypt 哈希为 60 字符");
        assertTrue(PasswordUtils.matchesBcrypt(raw, first));
        assertTrue(PasswordUtils.matchesBcrypt(raw, second));
        assertNotEquals(first, second, "同一明文两次摘要应因随机盐不同而不同");
        assertFalse(PasswordUtils.matchesBcrypt("wrong-password", first));
    }

    @Test
    void bcrypt判别与非bcrypt摘要互斥() {
        assertFalse(PasswordUtils.isBcrypt(null));
        assertFalse(PasswordUtils.isBcrypt(""));
        // 64 位十六进制是旧 SHA-256 方案的摘要形态
        assertFalse(PasswordUtils.isBcrypt("a".repeat(64)));
        assertTrue(PasswordUtils.isBcrypt(PasswordUtils.bcrypt("whatever")));
    }

    @Test
    void 旧算法校验路径对错误密码与脏数据返回false() {
        String salt = PasswordUtils.generateSalt();
        String stored = PasswordUtils.hash(salt, "correct-password");

        assertTrue(PasswordUtils.matchesLegacy("correct-password", salt, stored));
        assertFalse(PasswordUtils.matchesLegacy("wrong-password", salt, stored));
        assertFalse(PasswordUtils.matchesLegacy("correct-password", salt, null));
        assertFalse(PasswordUtils.matchesLegacy("correct-password", null, stored));
        // 库内脏数据不是合法十六进制时按不匹配处理，不能炸登录
        assertFalse(PasswordUtils.matchesLegacy("correct-password", salt, "not-hex!!"));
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
