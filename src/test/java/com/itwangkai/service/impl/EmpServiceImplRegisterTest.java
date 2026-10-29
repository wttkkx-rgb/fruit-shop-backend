package com.itwangkai.service.impl;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.EmpMapper;
import com.itwangkai.pojo.Emp;
import com.itwangkai.pojo.RegisterRequest;
import com.itwangkai.utils.PasswordUtils;
import com.itwangkai.utils.RoleUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自助注册回归。
 *
 * <p>注册接口是<b>唯一一个未登录就能往 user 表写数据的入口</b>，它的安全约束
 * 只能靠服务端保证。本类把这几条钉死：
 * <ul>
 *   <li>角色恒为 employee、状态恒为 active —— 注册通道永远产不出管理员</li>
 *   <li>主键与 merchantId 由服务端生成，不取自请求</li>
 *   <li>落库的是盐值 + 摘要，明文密码不落库也不回显</li>
 *   <li>账号重复 / 格式非法 / 密码过短都要在落库前挡下</li>
 *   <li>并发注册同一账号时，唯一索引冲突要转成可读提示而不是 500</li>
 * </ul>
 */
class EmpServiceImplRegisterTest {

    private EmpMapper empMapper;

    private EmpServiceImpl service;

    /**
     * {@code insert} 被调用<b>那一刻</b>的快照。
     *
     * <p>不能用 {@code ArgumentCaptor} 直接拿引用：{@code register()} 在
     * {@code insert} 之后会把实体上的 {@code password / passwordSalt / passwordHash}
     * 置空，captor 捕获的是<b>同一个对象</b>，断言时会读到清空后的值，
     * 于是「库里存的是盐值 + 摘要」这条永远失败、「明文密码不落库」这条永远假通过。
     */
    private Emp inserted;

    @BeforeEach
    void setUp() {
        empMapper = mock(EmpMapper.class);

        service = new EmpServiceImpl();
        ReflectionTestUtils.setField(service, "empMapper", empMapper);

        // 注册接口未登录，上下文里只有兜底商家；userId 为空是正常的
        MerchantContext.set("MERCHANT0001", "匿名用户");

        doAnswer(invocation -> {
            inserted = copyOf(invocation.getArgument(0));

            return null;
        }).when(empMapper).insert(any());
    }

    @AfterEach
    void tearDown() {
        // 静态 ThreadLocal：不清理会污染同一线程上的其它测试
        MerchantContext.clear();
    }

    private static Emp copyOf(Emp source) {
        Emp copy = new Emp();

        copy.setId(source.getId());
        copy.setMerchantId(source.getMerchantId());
        copy.setUsername(source.getUsername());
        copy.setName(source.getName());
        copy.setGender(source.getGender());
        copy.setRole(source.getRole());
        copy.setStatus(source.getStatus());
        copy.setHireDate(source.getHireDate());
        copy.setLastLoginAt(source.getLastLoginAt());
        copy.setPassword(source.getPassword());
        copy.setPasswordSalt(source.getPasswordSalt());
        copy.setPasswordHash(source.getPasswordHash());

        return copy;
    }

    private static RegisterRequest request(String username, String password, String name) {
        RegisterRequest request = new RegisterRequest();
        request.setUsername(username);
        request.setPassword(password);
        request.setName(name);

        return request;
    }

    private Emp captureInserted() {
        verify(empMapper).insert(any());
        assertTrue(inserted != null, "预期 register() 会调用 insert");

        return inserted;
    }

    @Test
    void 注册强制角色为员工状态为正常() {
        Emp created = service.register(request("new_user_01", "Fruit@2026", "新员工"));

        Emp inserted = captureInserted();

        assertEquals(RoleUtils.EMPLOYEE, inserted.getRole());
        assertEquals("active", inserted.getStatus());
        // 反向断言：注册通道绝不允许产出管理员，否则就是自助提权
        assertNotEquals(RoleUtils.ADMIN, inserted.getRole());
        assertNotEquals(RoleUtils.ADMIN, created.getRole());
    }

    @Test
    void 主键与商家由服务端生成而不取自请求() {
        // RegisterRequest 里根本没有 id / merchantId / role / status 字段，
        // 从类型上就堵住了 mass assignment；这里断言服务端确实自己填了值
        service.register(request("new_user_02", "Fruit@2026", "新员工"));

        Emp inserted = captureInserted();

        assertTrue(inserted.getId().startsWith("USR"), "主键应走 IdUtils 生成，形如 USRxxxx");
        // IdUtils.next("USR") = USR(3) + 13 位毫秒 + 3 位序号 = 19
        assertEquals(19, inserted.getId().length());
        assertEquals("MERCHANT0001", inserted.getMerchantId());
    }

    @Test
    void 落库的是盐值与摘要而不是明文密码() {
        String rawPassword = "Fruit@2026";

        Emp created = service.register(request("new_user_03", rawPassword, "新员工"));

        Emp inserted = captureInserted();

        assertEquals("", inserted.getPasswordSalt(), "BCrypt 自带盐，盐列写空串占位");
        assertTrue(PasswordUtils.isBcrypt(inserted.getPasswordHash()),
                "新写入的摘要必须是 BCrypt 格式");
        assertTrue(PasswordUtils.matchesBcrypt(rawPassword, inserted.getPasswordHash()));
        assertNotEquals(rawPassword, inserted.getPasswordHash(), "库里不能是明文");

        // 明文密码不留在实体里，也不回显给调用方
        assertNull(inserted.getPassword());
        assertNull(created.getPassword());
        assertNull(created.getPasswordSalt());
        assertNull(created.getPasswordHash());
    }

    @Test
    void 注册当天即为入职日期且最后登录时间为空() {
        service.register(request("new_user_04", "Fruit@2026", "新员工"));

        Emp inserted = captureInserted();

        assertEquals(LocalDate.now(), inserted.getHireDate());
        // 注册不等于登录，last_login_at 由首次登录时写入
        assertNull(inserted.getLastLoginAt());
    }

    @Test
    void 账号已存在时拒绝注册且不落库() {
        when(empMapper.countByUsername("fruit_user_01")).thenReturn(1L);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.register(request("fruit_user_01", "Fruit@2026", "重名")));

        assertTrue(error.getMessage().contains("已被注册"));
        verify(empMapper, never()).insert(any());
    }

    @Test
    void 并发下唯一索引冲突转成可读提示() {
        // 前置查询通过、insert 时被唯一索引拦下 —— 这是并发注册的真实形态，
        // 不能让它冒泡成 500「服务器内部错误」
        when(empMapper.countByUsername(anyString())).thenReturn(0L);
        doThrow(new DuplicateKeyException("Duplicate entry"))
                .when(empMapper).insert(any());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_05", "Fruit@2026", "新员工")));

        assertTrue(error.getMessage().contains("已被注册"));
    }

    @Test
    void 账号格式非法时拒绝() {
        // 太短、含空格、含中文、超长
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("ab", "Fruit@2026", "新员工")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new user", "Fruit@2026", "新员工")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("新员工账号", "Fruit@2026", "新员工")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("a".repeat(51), "Fruit@2026", "新员工")));

        verify(empMapper, never()).insert(any());
    }

    @Test
    void 账号为空时拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request(null, "Fruit@2026", "新员工")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("   ", "Fruit@2026", "新员工")));

        verify(empMapper, never()).insert(any());
    }

    @Test
    void 密码过短或与账号相同时拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_06", "12345", "新员工")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_06", "new_user_06", "新员工")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_06", null, "新员工")));

        verify(empMapper, never()).insert(any());
    }

    @Test
    void 姓名缺失或超长时拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_07", "Fruit@2026", null)));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_07", "Fruit@2026", "  ")));
        assertThrows(IllegalArgumentException.class,
                () -> service.register(request("new_user_07", "Fruit@2026", "名".repeat(51))));

        verify(empMapper, never()).insert(any());
    }

    @Test
    void 请求为空时拒绝() {
        assertThrows(IllegalArgumentException.class, () -> service.register(null));

        verify(empMapper, never()).insert(any());
    }

    @Test
    void 账号与姓名两端空白会被裁剪() {
        when(empMapper.countByUsername("new_user_08")).thenReturn(0L);

        service.register(request("  new_user_08  ", "Fruit@2026", "  新员工  "));

        Emp inserted = captureInserted();

        assertEquals("new_user_08", inserted.getUsername());
        assertEquals("新员工", inserted.getName());
    }
}
