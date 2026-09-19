package com.itwangkai.utils;

import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilsTest {

    private static final String SECRET =
            "unit-test-secret-key-at-least-32-bytes-long-0123456789";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", SECRET);
        ReflectionTestUtils.setField(jwtUtils, "configuredExpireMillis", 3_600_000L);
        jwtUtils.init();
    }

    @AfterEach
    void tearDown() {
        ReflectionTestUtils.setField(jwtUtils, "secret", "");
    }

    @Test
    void 生成并解析令牌可还原载荷() {
        Map<String, Object> claims = new HashMap<>();
        claims.put("id", "USR0001");
        claims.put("merchantId", "MERCHANT0001");
        claims.put("name", "林店长");

        String jwt = JwtUtils.genJWT(claims);
        Claims parsed = JwtUtils.parseJWT(jwt);

        assertEquals("USR0001", parsed.get("id"));
        assertEquals("MERCHANT0001", parsed.get("merchantId"));
        assertEquals("林店长", parsed.get("name"));
    }

    @Test
    void 令牌包含过期时间() {
        String jwt = JwtUtils.genJWT(Map.of("id", "USR0001"));
        Claims parsed = JwtUtils.parseJWT(jwt);

        assertTrue(parsed.getExpiration().getTime() > System.currentTimeMillis());
    }

    @Test
    void 篡改的令牌解析失败() {
        String jwt = JwtUtils.genJWT(Map.of("id", "USR0001"));
        String tampered = jwt.substring(0, jwt.length() - 4) + "AAAA";

        assertThrows(Exception.class, () -> JwtUtils.parseJWT(tampered));
    }

    @Test
    void 未配置密钥时拒绝初始化() {
        JwtUtils blank = new JwtUtils();
        ReflectionTestUtils.setField(blank, "secret", "");
        ReflectionTestUtils.setField(blank, "configuredExpireMillis", 3_600_000L);

        IllegalStateException error =
                assertThrows(IllegalStateException.class, blank::init);

        assertTrue(error.getMessage().contains("JWT_SECRET"), error.getMessage());
    }

    @Test
    void 密钥过短时拒绝初始化() {
        JwtUtils shortSecret = new JwtUtils();
        ReflectionTestUtils.setField(shortSecret, "secret", "too-short");
        ReflectionTestUtils.setField(shortSecret, "configuredExpireMillis", 3_600_000L);

        IllegalStateException error =
                assertThrows(IllegalStateException.class, shortSecret::init);

        assertTrue(error.getMessage().contains("过短"), error.getMessage());
    }

    @Test
    void 使用占位密钥时拒绝初始化() {
        JwtUtils placeholder = new JwtUtils();
        ReflectionTestUtils.setField(placeholder, "secret", "dev-only-change-me");
        ReflectionTestUtils.setField(placeholder, "configuredExpireMillis", 3_600_000L);

        IllegalStateException error =
                assertThrows(IllegalStateException.class, placeholder::init);

        assertTrue(error.getMessage().contains("占位"), error.getMessage());
    }
}
