package com.itwangkai.controller;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.EmpService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 员工接口的权限边界回归。
 *
 * <p>这里不测「列表 / 新增 / 删除要求管理员」——那三个靠 {@code @RequireAdmin}
 * 标注，已由 {@link com.itwangkai.interceptor.AdminCheckInterceptorTest} 覆盖。
 * 本类专测<b>不能靠注解表达</b>的那部分：{@code PUT} 与 {@code GET /{id}}
 * 要按「操作的是谁」区分，员工能改自己、不能改别人、更不能用自助入口给自己提权。
 */
class EmpControllerTest {

    private static final String CURRENT_USER = "USR0002";

    private EmpService empService;

    private EmpController controller;

    @BeforeEach
    void setUp() {
        empService = mock(EmpService.class);

        controller = new EmpController();
        ReflectionTestUtils.setField(controller, "empService", empService);

        MerchantContext.set("MERCHANT0001", "周运营", CURRENT_USER);
    }

    @AfterEach
    void tearDown() {
        MerchantContext.clear();
    }

    private static Emp emp(String id) {
        Emp emp = new Emp();
        emp.setId(id);
        return emp;
    }

    @Test
    void 员工可以修改自己的姓名头像与密码() {
        MerchantContext.setRole("employee");

        Emp payload = emp(CURRENT_USER);
        payload.setName("周运营");
        payload.setAvatar("https://example.com/a.png");
        payload.setPassword("newpass123");

        Result result = controller.update(payload);

        assertEquals(1, result.getCode());
        verify(empService).update(payload);
    }

    @Test
    void 员工不能修改他人资料() {
        MerchantContext.setRole("employee");

        Result result = controller.update(emp("USR0003"));

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("无权"));
        verify(empService, never()).update(any());
    }

    @Test
    void 员工不能通过自助入口给自己提权() {
        MerchantContext.setRole("employee");

        Emp payload = emp(CURRENT_USER);
        payload.setRole("admin");

        Result result = controller.update(payload);

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("职位"));
        // 关键：请求根本没到 service，库里 role 不会被改写
        verify(empService, never()).update(any());
    }

    @Test
    void 员工不能自行修改账号状态或入职日期() {
        MerchantContext.setRole("employee");

        Emp statusPayload = emp(CURRENT_USER);
        statusPayload.setStatus("active");
        assertEquals(0, controller.update(statusPayload).getCode());

        Emp hireDatePayload = emp(CURRENT_USER);
        hireDatePayload.setHireDate(LocalDate.now());
        assertEquals(0, controller.update(hireDatePayload).getCode());

        verify(empService, never()).update(any());
    }

    @Test
    void 管理员可以修改任意员工的职位与状态() {
        MerchantContext.setRole("admin");

        Emp payload = emp("USR0003");
        payload.setRole("admin");
        payload.setStatus("disabled");
        payload.setHireDate(LocalDate.now());

        Result result = controller.update(payload);

        assertEquals(1, result.getCode());
        verify(empService).update(payload);
    }

    @Test
    void 员工只能查看自己的资料() {
        MerchantContext.setRole("employee");
        when(empService.getById(anyString())).thenReturn(emp(CURRENT_USER));

        assertEquals(0, controller.getById("USR0003").getCode());
        // 别人的数据连查都不该查，避免通过存在性差异侧信道探测
        verify(empService, never()).getById(anyString());

        assertEquals(1, controller.getById(CURRENT_USER).getCode());
        verify(empService).getById(CURRENT_USER);
    }

    @Test
    void 管理员可以查看任意员工资料() {
        MerchantContext.setRole("admin");
        when(empService.getById("USR0003")).thenReturn(emp("USR0003"));

        assertEquals(1, controller.getById("USR0003").getCode());
        verify(empService).getById("USR0003");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 重置密码接口把临时密码放在响应里并标记强制改密() {
        MerchantContext.setRole("admin");
        when(empService.resetPassword("USR0003")).thenReturn("Kp7mQxRt9nWz");

        Result result = controller.resetPassword("USR0003");

        assertEquals(1, result.getCode(), result.getMsg());

        java.util.Map<String, Object> data = (java.util.Map<String, Object>) result.getData();

        assertEquals("Kp7mQxRt9nWz", data.get("temporaryPassword"),
                "临时密码必须回给管理员，否则没法转告员工");
        assertEquals(Boolean.TRUE, data.get("mustChangePassword"),
                "重置后必须提示前端该账号待改密");
    }

    @Test
    void 重置密码接口把目标id透传给服务层() {
        MerchantContext.setRole("admin");
        when(empService.resetPassword("USR0007")).thenReturn("xxxxxxxxxxxx");

        controller.resetPassword("USR0007");

        // 不能传当前登录用户 id：那会变成「管理员重置自己」。
        verify(empService).resetPassword("USR0007");
        verify(empService, never()).resetPassword(CURRENT_USER);
    }
}
