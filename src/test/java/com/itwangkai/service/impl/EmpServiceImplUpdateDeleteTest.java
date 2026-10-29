package com.itwangkai.service.impl;

import com.itwangkai.mapper.EmpMapper;
import com.itwangkai.pojo.Emp;
import com.itwangkai.utils.PasswordUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 改密与删除通道回归（2026-09-22 修复后补上）。
 *
 * <p>这两条通道此前各有一个「静默失效」的缺口，靠读代码看不出来，只有真实接口才暴露：
 * <ul>
 *   <li><b>改密不做强度校验</b>：{@code update()} 直接从入参取密码去哈希，
 *       从未调用 {@code validatePassword}。实测把密码设成 {@code "1"} 也返回 success，
 *       并且该密码<b>立刻能登录</b>（同一密码走 /register 会被拦）。</li>
 *   <li><b>影响 0 行也报成功</b>：id 不存在时 UPDATE / DELETE 影响 0 行，
 *       接口照样返回 success。重置密码场景下会提示「已重置」而密码其实没变。</li>
 * </ul>
 * 本类把这两条钉死：只认长度合法的密码，只接受真正命中行的更新与删除。
 */
@ExtendWith(MockitoExtension.class)
class EmpServiceImplUpdateDeleteTest {

    private static final String EXISTING_ID = "USR0001";

    @Mock
    private EmpMapper empMapper;

    private EmpServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EmpServiceImpl();
        ReflectionTestUtils.setField(service, "empMapper", empMapper);
    }

    private Emp existing() {
        Emp emp = new Emp();
        emp.setId(EXISTING_ID);
        emp.setUsername("fruit_user_01");

        return emp;
    }

    /** 构造一个「目标行确实存在」的前置条件（update 会先 getById 确认）。 */
    private void givenTargetExists() {
        when(empMapper.getById(EXISTING_ID)).thenReturn(existing());
    }

    private Emp updatePayload(String password) {
        Emp emp = new Emp();
        emp.setId(EXISTING_ID);
        emp.setPassword(password);

        return emp;
    }

    /** 执行一次 update 并返回真正交给 mapper 的实体。 */
    private Emp captureUpdate(Emp payload) {
        service.update(payload);

        ArgumentCaptor<Emp> captor = ArgumentCaptor.forClass(Emp.class);
        verify(empMapper).update(captor.capture());

        return captor.getValue();
    }

    // ---------- 缺口一：改密通道的密码强度校验 ----------

    @Test
    void 改密时密码过短被拒绝且不落库() {
        givenTargetExists();

        for (String weak : new String[]{"1", "12", "abc", "12345"}) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> service.update(updatePayload(weak)));

            assertTrue(error.getMessage().contains("6~64"), "应给出长度提示，实际：" + error.getMessage());
        }

        verify(empMapper, never()).update(any());
    }

    @Test
    void 空白密码视为不改密而不是报错() {
        givenTargetExists();

        // 语义约定：只有「非空白」的密码才算一次改密请求。
        // 前端 updateEmployeeProfile 在不改密码时根本不带 password 字段，
        // 空串 / 纯空白同理应视为「不改」，而不是「把密码设成空」——
        // 若在这里报错，管理员单纯改个姓名就会被拦下。
        Emp sent = captureUpdate(updatePayload("   "));

        assertNull(sent.getPasswordSalt(), "空白密码不应触发改密");
        assertNull(sent.getPasswordHash());
    }

    @Test
    void 改密时密码超长被拒绝() {
        givenTargetExists();

        assertThrows(IllegalArgumentException.class,
                () -> service.update(updatePayload("a".repeat(65))));

        verify(empMapper, never()).update(any());
    }

    @Test
    void 合法密码改密写入盐值与摘要且明文不落库() {
        givenTargetExists();

        String rawPassword = "Fruit@2026";
        Emp sent = captureUpdate(updatePayload(rawPassword));

        assertEquals("", sent.getPasswordSalt(), "BCrypt 自带盐，盐列写空串占位");
        assertTrue(PasswordUtils.isBcrypt(sent.getPasswordHash()), "新写入的摘要必须是 BCrypt 格式");
        assertTrue(PasswordUtils.matchesBcrypt(rawPassword, sent.getPasswordHash()));
        assertNotEquals(rawPassword, sent.getPasswordHash(), "库里不能是明文");
        assertNull(sent.getPassword(), "明文密码不应随实体进入 mapper");
    }

    @Test
    void 不带密码更新时不触碰密码字段() {
        givenTargetExists();

        Emp sent = captureUpdate(updatePayload(null));

        // EmpMapper.xml 里只有 salt/hash 同时非空才写这两列，
        // 这里保持为 null 才能做到「改姓名不会把密码清掉」
        assertNull(sent.getPasswordSalt());
        assertNull(sent.getPasswordHash());
    }

    // ---------- 缺口二：影响 0 行不能报成功 ----------

    @Test
    void 更新不存在的员工被拒绝且不执行更新() {
        when(empMapper.getById(EXISTING_ID)).thenReturn(null);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.update(updatePayload("Fruit@2026")));

        assertTrue(error.getMessage().contains("员工不存在"), "实际：" + error.getMessage());
        verify(empMapper, never()).update(any());
    }

    @Test
    void 更新时id为空被拒绝() {
        Emp emp = new Emp();
        emp.setPassword("Fruit@2026");

        assertThrows(IllegalArgumentException.class, () -> service.update(emp));
        assertThrows(IllegalArgumentException.class, () -> service.update(null));

        verify(empMapper, never()).update(any());
    }

    @Test
    void 删除影响零行时报错而不是静默成功() {
        // 传了不存在的 id：DELETE 影响 0 行，接口不能返回 success
        when(empMapper.delete(anyList())).thenReturn(0);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.delete(List.of("USR_NOT_EXIST")));

        assertTrue(error.getMessage().contains("未删除任何员工"), "实际：" + error.getMessage());
    }

    @Test
    void 删除真正命中行时不报错() {
        when(empMapper.delete(anyList())).thenReturn(2);

        service.delete(List.of("USR0001", "USR0002"));

        verify(empMapper).delete(anyList());
    }

    @Test
    void 删除空列表被拒绝且不访问数据库() {
        assertThrows(IllegalArgumentException.class, () -> service.delete(List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.delete(null));

        verify(empMapper, never()).delete(anyList());
    }
}
