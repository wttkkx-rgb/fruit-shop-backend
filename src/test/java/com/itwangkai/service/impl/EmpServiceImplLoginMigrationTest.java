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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登录密码校验 + 存量账号 BCrypt 透明迁移的回归。
 *
 * <p>密码校验原先在 SQL 里用 {@code SHA2(CONCAT(salt, ?), 256)} 完成；
 * 升级 BCrypt 后校验挪进 Java 侧，并承诺「存量账号登录一次即迁移」。
 * 本类钉住四条行为：旧账号校验通过并迁移、新账号直接 BCrypt 校验、
 * 密码错误不迁移、敏感字段不得出服务。
 */
@ExtendWith(MockitoExtension.class)
class EmpServiceImplLoginMigrationTest {

    private static final String USERNAME = "fruit_user_01";

    private static final String RAW_PASSWORD = "Fruit@2026";

    @Mock
    private EmpMapper empMapper;

    private EmpServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EmpServiceImpl();
        ReflectionTestUtils.setField(service, "empMapper", empMapper);
    }

    /** 构造一条库内「旧算法」账号记录：盐 + SHA-256 摘要。 */
    private Emp legacyUser() {
        Emp stored = new Emp();
        stored.setId("USR0001");
        stored.setUsername(USERNAME);
        stored.setPasswordSalt(PasswordUtils.generateSalt());
        stored.setPasswordHash(PasswordUtils.hash(stored.getPasswordSalt(), RAW_PASSWORD));
        stored.setPassword(null);

        return stored;
    }

    @Test
    void 旧算法账号登录成功并当场迁移为bcrypt() {
        Emp stored = legacyUser();
        when(empMapper.getByUsername(USERNAME)).thenReturn(stored);

        Emp loginRequest = new Emp();
        loginRequest.setUsername(USERNAME);
        loginRequest.setPassword(RAW_PASSWORD);

        Emp result = service.login(loginRequest);

        assertNotNull(result, "正确密码必须登录成功");

        ArgumentCaptor<Emp> captor = ArgumentCaptor.forClass(Emp.class);
        verify(empMapper).update(captor.capture());

        Emp upgrade = captor.getValue();
        assertEquals("USR0001", upgrade.getId(), "迁移只能发生在登录账号自己身上");
        assertTrue(PasswordUtils.isBcrypt(upgrade.getPasswordHash()),
                "迁移后的摘要必须是 BCrypt 格式");
        assertTrue(PasswordUtils.matchesBcrypt(RAW_PASSWORD, upgrade.getPasswordHash()),
                "迁移后的摘要必须仍能校验原密码");
        assertEquals("", upgrade.getPasswordSalt(), "迁移时清空旧盐值");
    }

    @Test
    void bcrypt账号登录成功且不再重复迁移() {
        Emp stored = legacyUser();
        stored.setPasswordHash(PasswordUtils.bcrypt(RAW_PASSWORD));
        stored.setPasswordSalt("");
        when(empMapper.getByUsername(USERNAME)).thenReturn(stored);

        Emp loginRequest = new Emp();
        loginRequest.setUsername(USERNAME);
        loginRequest.setPassword(RAW_PASSWORD);

        assertNotNull(service.login(loginRequest));

        // 已是 BCrypt 的账号没有可迁移的东西，不允许多写一次库
        verify(empMapper, never()).update(any());
        verify(empMapper).updateLastLoginAt(eq("USR0001"), any());
    }

    @Test
    void 旧算法账号密码错误时不迁移() {
        when(empMapper.getByUsername(USERNAME)).thenReturn(legacyUser());

        Emp loginRequest = new Emp();
        loginRequest.setUsername(USERNAME);
        loginRequest.setPassword("wrong-password");

        assertNull(service.login(loginRequest), "密码错误必须登录失败");
        verify(empMapper, never()).update(any());
    }

    @Test
    void 不存在的账号返回null且不泄露账号是否存在() {
        when(empMapper.getByUsername(USERNAME)).thenReturn(null);

        Emp loginRequest = new Emp();
        loginRequest.setUsername(USERNAME);
        loginRequest.setPassword(RAW_PASSWORD);

        assertNull(service.login(loginRequest));
        verify(empMapper, never()).update(any());
        verify(empMapper, never()).updateLastLoginAt(any(), any());
    }

    @Test
    void 登录成功返回的实体不带敏感字段() {
        Emp stored = legacyUser();
        when(empMapper.getByUsername(USERNAME)).thenReturn(stored);

        Emp loginRequest = new Emp();
        loginRequest.setUsername(USERNAME);
        loginRequest.setPassword(RAW_PASSWORD);

        Emp result = service.login(loginRequest);

        assertNull(result.getPassword());
        assertNull(result.getPasswordSalt());
        assertNull(result.getPasswordHash());
    }

    @Test
    void 账号或密码缺失时拒绝并提示() {
        Emp empty = new Emp();

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.login(empty));

        assertTrue(error.getMessage().contains("账号和密码"));
    }
}
