package com.itwangkai.interceptor;

import com.itwangkai.anno.RequireAdmin;
import com.itwangkai.common.MerchantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 管理员拦截器回归。
 *
 * <p>直接驱动 {@code preHandle}，不经过 MVC 容器：这里要验证的是
 * 「角色 → 放行/拒绝」的判定本身，用 MockMvc 只会把 JSON 序列化等
 * 无关变量引进来，一个 converter 配置变化就会让权限测试变得不可信。
 */
class AdminCheckInterceptorTest {

    private final AdminCheckInterceptor interceptor = new AdminCheckInterceptor();

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest("GET", "/merchant");
        response = new MockHttpServletResponse();
        MerchantContext.set("MERCHANT0001", "测试用户", "USR0002");
    }

    @AfterEach
    void tearDown() {
        // 静态 ThreadLocal：不清理会污染同一线程上的其它测试
        MerchantContext.clear();
    }

    private boolean invoke(String methodName) throws Exception {
        HandlerMethod handlerMethod = new HandlerMethod(
                new ProbeController(),
                ProbeController.class.getMethod(methodName));

        return interceptor.preHandle(request, response, handlerMethod);
    }

    @Test
    void 管理员可访问受保护接口() throws Exception {
        MerchantContext.setRole("admin");

        assertTrue(invoke("adminOnly"));
        assertTrue(response.getContentAsString().isEmpty(), "放行时不应写入响应体");
    }

    @Test
    void 员工访问受保护接口被拒绝() throws Exception {
        MerchantContext.setRole("employee");

        assertFalse(invoke("adminOnly"));
        assertTrue(response.getContentAsString().contains("仅管理员"),
                "拒绝原因必须回传，否则前端只能提示「请求失败」");
    }

    @Test
    void 历史中文角色值也能被正确判定() throws Exception {
        // 库里可能还残留旧中文岗位名，走归一化后行为必须与新值一致
        MerchantContext.setRole("管理员");
        assertTrue(invoke("adminOnly"));

        MerchantContext.setRole("仓管");
        assertFalse(invoke("adminOnly"));
    }

    @Test
    void 角色缺失时按最小权限拒绝() throws Exception {
        // 未登录 / 上下文为空 —— 不能因为「判定不出来」就放行
        MerchantContext.clear();

        assertFalse(invoke("adminOnly"));
    }

    @Test
    void 未标注注解的接口对员工放行() throws Exception {
        MerchantContext.setRole("employee");

        assertTrue(invoke("open"));
    }

    @Test
    void 类级注解对所有方法生效() throws Exception {
        HandlerMethod handlerMethod = new HandlerMethod(
                new ClassLevelController(),
                ClassLevelController.class.getMethod("any"));

        MerchantContext.setRole("employee");
        assertFalse(interceptor.preHandle(request, response, handlerMethod));
    }

    @Test
    void 非方法处理对象直接放行() throws Exception {
        // 跨域预检等场景的 handler 不是 HandlerMethod，没有接口语义可判定
        MerchantContext.setRole("employee");

        assertTrue(interceptor.preHandle(request, response, new Object()));
    }

    /** 探针 Controller：一个受保护接口 + 一个开放接口。 */
    @RestController
    static class ProbeController {

        @RequireAdmin
        @GetMapping("/admin-only")
        public String adminOnly() {
            return "ok";
        }

        @GetMapping("/open")
        public String open() {
            return "ok";
        }
    }

    /** 类级注解探针。 */
    @RequireAdmin
    @RestController
    static class ClassLevelController {

        @GetMapping("/any")
        public String any() {
            return "ok";
        }
    }
}
