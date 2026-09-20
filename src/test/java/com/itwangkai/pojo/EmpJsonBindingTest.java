package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <p>JSON 绑定契约测试：锁死「哪些字段能进来、哪些字段能出去」。
 *
 * <p><b>回归背景</b>（这是一次真实故障）：
 * {@code Emp.password} 曾用 {@code @JsonIgnore} 标注，意图是「密码不要出现在响应里」。
 * 但 Jackson 3 把 {@code @JsonIgnore} 理解为<b>读写双向屏蔽</b>，
 * 导致 {@code POST /login} 收到的 password 被静默丢弃、永远为 null，
 * {@code EmpServiceImpl.login} 因此固定抛「请输入账号和密码」，
 * 表现为「密码明明填了、就是登不进去」。
 *
 * <p>正确写法是 {@code @JsonProperty(access = WRITE_ONLY)}：入参可写、出参屏蔽。
 *
 * <p>本测试用<b>Spring 装配的真实转换器实例</b>（而非裸 new）验证，
 * 确保与线上 HTTP 消息转换路径完全一致。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "jwt.secret=integration-test-secret-key-at-least-32-bytes-0123456789"
})
class EmpJsonBindingTest {

    /** Spring 装配的实例与 HTTP 消息转换器同源。 */
    @Autowired
    private ObjectMapper objectMapper;

    private static final String LOGIN_JSON =
            "{\"username\":\"admin\",\"password\":\"123456\"}";

    @Test
    @DisplayName("登录入参：password 必须能被反序列化进来，否则登录永远失败")
    void 反序列化时password必须被接收() {
        Emp emp = objectMapper.readValue(LOGIN_JSON, Emp.class);

        assertEquals("admin", emp.getUsername(), "username 应正常绑定");
        assertNotNull(emp.getPassword(),
                "password 反序列化后不能为 null —— 若为 null 说明注解把读方向也屏蔽了，登录必然失败");
        assertEquals("123456", emp.getPassword(), "password 内容应与请求体一致");
    }

    @Test
    @DisplayName("响应出参：password / passwordSalt / passwordHash 都不得泄露")
    void 序列化时敏感字段必须被屏蔽() {
        Emp emp = new Emp();
        emp.setUsername("admin");
        emp.setPassword("123456");
        emp.setPasswordSalt("SALT_SHOULD_NOT_LEAK");
        emp.setPasswordHash("HASH_SHOULD_NOT_LEAK");

        String json = objectMapper.writeValueAsString(emp);

        assertFalse(json.contains("123456"), "明文密码绝不能出现在响应里：" + json);
        assertFalse(json.contains("SALT_SHOULD_NOT_LEAK"), "盐值绝不能出现在响应里：" + json);
        assertFalse(json.contains("HASH_SHOULD_NOT_LEAK"), "密码摘要绝不能出现在响应里：" + json);
        assertFalse(json.contains("password"), "password 相关字段名都不应出现：" + json);
        assertTrue(json.contains("admin"), "非敏感字段应正常序列化：" + json);
    }

    @Test
    @DisplayName("WRITE_ONLY 语义：只写不读，是本次故障的修复锚点")
    void WRITE_ONLY是password字段的约束写法() throws Exception {
        JsonProperty annotation = Emp.class.getDeclaredField("password")
                .getAnnotation(JsonProperty.class);

        assertNotNull(annotation, "password 必须标 @JsonProperty，否则无法描述读写方向");
        assertEquals(JsonProperty.Access.WRITE_ONLY, annotation.access(),
                "password 必须是 WRITE_ONLY：能被反序列化进来，但不出现在序列化结果里");

        JsonIgnore ignore = Emp.class.getDeclaredField("password").getAnnotation(JsonIgnore.class);
        assertNull(ignore, "password 上不能再有 @JsonIgnore，它会连读方向一起屏蔽");
    }

    private static void assertNull(Object value, String message) {
        assertTrue(value == null, message);
    }
}
