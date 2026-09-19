package com.itwangkai.fruitshopbackend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * 上下文加载冒烟测试。
 *
 * <p>{@code jwt.secret} 必须显式提供测试值：生产配置里该项默认为空，
 * 且 JwtUtils 在密钥缺失/过短时会拒绝启动，这正是预期行为。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "jwt.secret=integration-test-secret-key-at-least-32-bytes-0123456789"
})
class FruitShopBackendApplicationTests {

    @Test
    void contextLoads() {
    }

}
