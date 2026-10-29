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

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 重置密码通道回归（2026-10-22 把默认密码 123456 换掉之后补上）。
 *
 * <p>改造前的实现是前端写死 {@code '123456'}、走 {@code PUT /merchant} 提交：
 * <ul>
 *   <li>默认密码是公开常量，谁猜到某个账号刚被重置就能直接登进去；</li>
 *   <li>这条路径复用通用资料更新接口，后端没有任何「谁在重置谁的密码」的概念；</li>
 *   <li>重置后不留标记，员工可以一直用着这串弱口令。</li>
 * </ul>
 * 新通道 {@code resetPassword(id)} 要同时满足三件事，本类逐条钉死：
 * 密码随机、明文只在返回值里出现一次、写库时置 must_change_password。
 */
@ExtendWith(MockitoExtension.class)
class EmpServiceImplResetPasswordTest {

    private static final String EXISTING_ID = "USR0002";

    @Mock
    private EmpMapper empMapper;

    private EmpServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EmpServiceImpl();
        ReflectionTestUtils.setField(service, "empMapper", empMapper);
    }

    private void givenTargetExists() {
        Emp existing = new Emp();
        existing.setId(EXISTING_ID);
        existing.setUsername("fruit_user_02");
        existing.setName("周运营");
        existing.setStatus("active");

        when(empMapper.getById(EXISTING_ID)).thenReturn(existing);
    }

    /** 执行一次重置并返回真正交给 mapper 的实体。 */
    private Emp captureUpdate(String returnedPassword) {
        ArgumentCaptor<Emp> captor = ArgumentCaptor.forClass(Emp.class);
        verify(empMapper).update(captor.capture());

        Emp patch = captor.getValue();

        // 顺手校验「返回的明文能对上写库的摘要」，否则管理员拿到的密码是废的
        assertNotNull(patch.getPasswordSalt(), "必须写入盐值占位");
        assertTrue(PasswordUtils.isBcrypt(patch.getPasswordHash()),
                "新写入的摘要必须是 BCrypt 格式");
        assertTrue(PasswordUtils.matchesBcrypt(returnedPassword, patch.getPasswordHash()),
                "返回值必须就是写进库里的那串密码，不能是另行生成的另一串");

        return patch;
    }

    @Test
    void 重置密码会写入新盐值新摘要并置强制改密标记() {
        givenTargetExists();

        String temporaryPassword = service.resetPassword(EXISTING_ID);

        Emp patch = captureUpdate(temporaryPassword);

        assertEquals(EXISTING_ID, patch.getId());
        assertEquals(Boolean.TRUE, patch.getMustChangePassword(), "重置后必须标记为待改密");
        assertEquals("", patch.getPasswordSalt(),
                "BCrypt 自带盐，盐列写空串占位（列 NOT NULL）");
        assertEquals(60, patch.getPasswordHash().length(),
                "BCrypt 摘要 60 字符，须落在 user.password_hash CHAR(64) 内");
        assertNull(patch.getPassword(), "明文密码不能留在实体里传给 mapper");
    }

    @Test
    void 重置密码不会顺手改掉员工的资料字段() {
        givenTargetExists();

        String temporaryPassword = service.resetPassword(EXISTING_ID);
        Emp patch = captureUpdate(temporaryPassword);

        // 这些字段为 null，EmpMapper.xml 的 <if> 才会跳过它们。
        // 一旦这里被填上值，就会把员工改了一半的资料覆盖掉。
        assertNull(patch.getName(), "不能碰姓名");
        assertNull(patch.getRole(), "不能碰角色");
        assertNull(patch.getStatus(), "不能碰账号状态");
        assertNull(patch.getHireDate(), "不能碰入职日期");
        assertNull(patch.getAvatar(), "不能碰头像");
    }

    @Test
    void 两次重置得到的临时密码不同() {
        givenTargetExists();

        Set<String> seen = new HashSet<>();

        for (int i = 0; i < 50; i++) {
            assertTrue(seen.add(service.resetPassword(EXISTING_ID)),
                    "第 " + (i + 1) + " 次重置产生了重复密码，随机源有问题");
        }
    }

    @Test
    void 目标员工不存在时直接报错而不是假成功() {
        when(empMapper.getById(EXISTING_ID)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword(EXISTING_ID));

        assertTrue(exception.getMessage().contains("员工不存在"), exception.getMessage());
        // 关键断言：不能发生任何写入。旧实现里 UPDATE 影响 0 行照样返回 success，
        // 管理员看到一串临时密码、员工却根本登不上。
        verify(empMapper, never()).update(any());
    }

    @Test
    void id为空时拒绝执行() {
        assertThrows(IllegalArgumentException.class, () -> service.resetPassword("   "));
        verify(empMapper, never()).update(any());
    }

    @Test
    void 本人改密成功后解除强制改密标记() {
        givenTargetExists();

        Emp payload = new Emp();
        payload.setId(EXISTING_ID);
        payload.setPassword("my-new-password");

        service.update(payload);

        Emp patch = captureUpdate("my-new-password");

        // 前端登录后弹的那个改密框，提交的就是这条路径。
        // 标记不清掉的话，用户改完密码重新登录还会被再拦一次。
        assertEquals(Boolean.FALSE, patch.getMustChangePassword(),
                "改密成功必须把 must_change_password 置回 false");
    }

    @Test
    void 只改资料不改密码时不触碰强制改密标记() {
        givenTargetExists();

        Emp payload = new Emp();
        payload.setId(EXISTING_ID);
        payload.setName("新名字");

        service.update(payload);

        ArgumentCaptor<Emp> captor = ArgumentCaptor.forClass(Emp.class);
        verify(empMapper).update(captor.capture());

        // null 才会被 EmpMapper.xml 的 <if> 跳过。
        // 若这里被赋成 false，员工改个昵称就顺手绕过了强制改密。
        assertNull(captor.getValue().getMustChangePassword(),
                "没改密码时不能重写 must_change_password");
        assertNull(captor.getValue().getPasswordHash());
        assertNull(captor.getValue().getPasswordSalt());
    }

    @Test
    void 新增员工不传密码时不再兜底成123456() {
        Emp emp = new Emp();
        emp.setUsername("new_employee");
        emp.setName("新同事");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> service.add(emp));

        assertTrue(exception.getMessage().contains("初始密码"), exception.getMessage());
        verify(empMapper, never()).insert(any());
    }

    @Test
    void 临时密码不是那个被换掉的旧常量() {
        givenTargetExists();

        // 直接钉死「不要再出现 123456」：即便将来有人把生成逻辑改回去，
        // 这条断言会立刻变红。
        for (int i = 0; i < 20; i++) {
            assertNotEquals("123456", service.resetPassword(EXISTING_ID));
        }
    }
}
