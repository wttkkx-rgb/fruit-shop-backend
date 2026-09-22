package com.itwangkai.interceptor;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.utils.JwtUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录拦截器白名单回归。
 *
 * <p>白名单直接决定「哪些接口不需要 token」，写错就等于把受保护接口暴露出去，
 * 所以这里逐条钉死：登录、注册、探活、预检放行；其余一律拒绝。
 *
 * <p>重点回归的是<b>精确匹配</b>：历史实现用 {@code contains("/login")}，
 * 那样 {@code /merchant/x/login} 这类路径会被静默放行。改成集合精确匹配后，
 * 这条用例用来防止有人再改回子串判断。
 */
class LoginCheckInterceptorTest {

    /** 与 JwtUtilsTest 使用同一密钥：JwtUtils 的密钥是静态字段，避免两个测试类互相覆盖。 */
    private static final String SECRET =
            "unit-test-secret-key-at-least-32-bytes-long-0123456789";

    private static final Object DUMMY_HANDLER = new Object();

    private final LoginCheckInterceptor interceptor = new LoginCheckInterceptor();

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        // JwtUtils 的密钥是静态字段、init() 是包内可见（@PostConstruct 由容器调用），
        // 这里手动初始化一次，让本测试能自己签出合法令牌 —— 不依赖 Spring 容器。
        // 注意与 JwtUtilsTest 用同一个 SECRET，否则两个测试类会互相覆盖静态密钥。
        JwtUtils jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", SECRET);
        ReflectionTestUtils.setField(jwtUtils, "configuredExpireMillis", 3_600_000L);
        ReflectionTestUtils.invokeMethod(jwtUtils, "init");
    }

    @AfterEach
    void tearDown() {
        // 静态 ThreadLocal：不清理会污染同一线程上的其它测试
        MerchantContext.clear();
    }

    private boolean preHandle(String method, String uri, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);

        if (token != null) {
            request.addHeader("token", token);
        }

        response = new MockHttpServletResponse();

        return interceptor.preHandle(request, response, DUMMY_HANDLER);
    }

    private static String token(Map<String, Object> claims) {
        return JwtUtils.genJWT(claims);
    }

    @Test
    void 登录接口免鉴权() throws Exception {
        assertTrue(preHandle("POST", "/login", null));
        assertTrue(response.getContentAsString().isEmpty(), "放行时不应写入响应体");
    }

    @Test
    void 注册接口免鉴权() throws Exception {
        // 注册必然是未登录状态发起的，不放行的话前端会拿到 NOT_LOGIN
        assertTrue(preHandle("POST", "/register", null));
        assertTrue(response.getContentAsString().isEmpty(), "放行时不应写入响应体");
    }

    @Test
    void 探活接口免鉴权() throws Exception {
        assertTrue(preHandle("GET", "/actuator/health", null));
    }

    @Test
    void 跨域预检请求直接放行() throws Exception {
        assertTrue(preHandle("OPTIONS", "/merchant", null));
    }

    @Test
    void 受保护接口缺少令牌时拒绝() throws Exception {
        assertFalse(preHandle("GET", "/merchant", null));

        assertEquals("application/json;charset=UTF-8", response.getContentType());
        assertTrue(response.getContentAsString().contains("NOT_LOGIN"),
                "拒绝响应必须带 NOT_LOGIN 契约标记，前端据此跳登录页");
    }

    @Test
    void 路径只是包含login字样时不放行() throws Exception {
        // 子串匹配会把这几个路径当成登录接口放行，这是精确匹配的核心回归点
        assertFalse(preHandle("GET", "/merchant/x/login", null));
        assertFalse(preHandle("GET", "/merchant/login/list", null));
        assertFalse(preHandle("POST", "/login/backdoor", null));
    }

    @Test
    void 路径只是包含register字样时不放行() throws Exception {
        assertFalse(preHandle("GET", "/merchant/register", null));
        assertFalse(preHandle("POST", "/register/extra", null));
    }

    @Test
    void 令牌非法时拒绝() throws Exception {
        assertFalse(preHandle("GET", "/merchant", "not-a-jwt"));
        assertFalse(preHandle("GET", "/merchant", "a.b.c"));
    }

    @Test
    void 令牌合法时放行并写入上下文() throws Exception {
        Map<String, Object> claims = new HashMap<>();
        claims.put(MerchantContext.CLAIM_USER_ID, "USR0021");
        claims.put(MerchantContext.CLAIM_MERCHANT_ID, "MERCHANT0001");
        claims.put(MerchantContext.CLAIM_NAME, "超级管理员");
        claims.put(MerchantContext.CLAIM_ROLE, "admin");

        assertTrue(preHandle("GET", "/merchant", token(claims)));

        assertEquals("MERCHANT0001", MerchantContext.merchantId());
        assertEquals("USR0021", MerchantContext.userId());
        assertEquals("超级管理员", MerchantContext.operatorName());
        assertTrue(MerchantContext.isAdmin(), "role 声明应被解析进上下文并识别为管理员");
        assertNotNull(response);
    }

    @Test
    void 令牌里角色为未知值时不视为管理员() throws Exception {
        Map<String, Object> claims = new HashMap<>();
        claims.put(MerchantContext.CLAIM_USER_ID, "USR0003");
        claims.put(MerchantContext.CLAIM_MERCHANT_ID, "MERCHANT0001");
        claims.put(MerchantContext.CLAIM_ROLE, "仓管");

        assertTrue(preHandle("GET", "/merchant", token(claims)));
        // 归一化是白名单 fail-closed：认不出的角色一律降级为员工
        assertFalse(MerchantContext.isAdmin());
    }
}
