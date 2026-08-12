package com.itwangkai.service;

import com.itwangkai.exception.DeepSeekException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeepSeekClientTest {

    @Test
    void 未配置Key时chat抛出DeepSeek异常() {
        DeepSeekClient client = new DeepSeekClient(
                "https://api.deepseek.com", "", 60, null);

        DeepSeekException ex = assertThrows(DeepSeekException.class,
                () -> client.chat(java.util.List.of(), java.util.List.of(), "deepseek-v4-flash", 100));

        assertTrue(ex.getMessage().contains("DEEPSEEK_NOT_CONFIGURED"));
    }
}
