package com.itwangkai.service;

import com.itwangkai.mapper.AiModelConfigMapper;
import com.itwangkai.pojo.AiModelConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 模型配置服务的行为钉子：密钥留空语义、掩码、校验门槛、热切换触发。
 *
 * <p>注册表 {@link AiModelRegistry} 全程 mock——热切换的真实行为由
 * 「保存后 swap 被调用」这条断言保证，模型构建本身不联网。
 */
@ExtendWith(MockitoExtension.class)
class AiModelConfigServiceTest {

    private static final String OLD_KEY = "sk-old-key-abcdef1234";

    @Mock
    private AiModelConfigMapper mapper;

    @Mock
    private AiModelRegistry registry;

    private AiModelConfigService service;

    @BeforeEach
    void setUp() {
        service = new AiModelConfigService(mapper, registry);
    }

    private AiModelConfig validForm() {
        AiModelConfig form = new AiModelConfig();
        form.setBaseUrl("https://api.deepseek.com/v1");
        form.setModelName("deepseek-v4-pro");
        form.setMaxTokens(4096);
        form.setTemperature(new BigDecimal("0.30"));
        form.setTimeoutSeconds(60);
        return form;
    }

    @Test
    void 密钥留空表示保留原值() {
        AiModelConfig stored = validForm();
        stored.setApiKey(OLD_KEY);
        when(mapper.getById()).thenReturn(stored);

        AiModelConfig form = validForm();
        form.setApiKey("");
        service.save(form, "店长");

        ArgumentCaptor<AiModelConfig> captor = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper).upsert(captor.capture());
        assertEquals(OLD_KEY, captor.getValue().getApiKey(),
                "空 Key 必须落成已存密钥——前端只拿掩码，回传明文既不安全也无必要");
        assertEquals("店长", captor.getValue().getUpdatedBy());
        verify(registry).swap(any());
    }

    @Test
    void 新密钥直接覆盖并触发热切换() {
        when(mapper.getById()).thenReturn(null);
        // save 末尾的回显会走 effective()，表里没记录时回退环境变量默认值
        when(registry.envSpec()).thenReturn(new AiModelRegistry.ModelSpec(
                "https://api.deepseek.com/v1", OLD_KEY, "deepseek-flash",
                4096, 0.3, java.time.Duration.ofSeconds(60)));

        AiModelConfig form = validForm();
        form.setApiKey("sk-brand-new-key");
        service.save(form, "店长");

        ArgumentCaptor<AiModelConfig> captor = ArgumentCaptor.forClass(AiModelConfig.class);
        verify(mapper).upsert(captor.capture());
        assertEquals("sk-brand-new-key", captor.getValue().getApiKey());
        verify(registry).swap(any());
    }

    @Test
    void 校验不通过时不写库不切换() {
        AiModelConfig form = validForm();
        form.setBaseUrl("api.deepseek.com");  // 缺协议头

        assertThrows(IllegalArgumentException.class, () -> service.save(form, "店长"));

        verify(mapper, never()).upsert(any());
        verify(registry, never()).swap(any());
    }

    @Test
    void maxTokens与温度与超时都有区间门槛() {
        AiModelConfig tooFew = validForm();
        tooFew.setMaxTokens(64);
        assertThrows(IllegalArgumentException.class, () -> service.save(tooFew, "店长"));

        AiModelConfig tooHot = validForm();
        tooHot.setTemperature(new BigDecimal("2.5"));
        assertThrows(IllegalArgumentException.class, () -> service.save(tooHot, "店长"));

        AiModelConfig tooFast = validForm();
        tooFast.setTimeoutSeconds(1);
        assertThrows(IllegalArgumentException.class, () -> service.save(tooFast, "店长"));

        verify(mapper, never()).upsert(any());
    }

    @Test
    void 给前端的视图密钥必须掩码() {
        AiModelConfig stored = validForm();
        stored.setApiKey(OLD_KEY);
        when(mapper.getById()).thenReturn(stored);

        AiModelConfig view = service.maskedView();

        assertFalse(view.getApiKey().contains("old-key"), "掩码不能包含明文段");
        assertTrue(view.getApiKey().endsWith("1234"), "保留末 4 位帮助确认是哪把钥匙");
    }

    @Test
    void 未配置密钥时不算已配置() {
        AiModelConfig stored = validForm();
        stored.setApiKey("");
        when(mapper.getById()).thenReturn(stored);

        assertFalse(service.isConfigured(), "空 Key 必须走本地降级而不是打一轮超时");
    }

    @Test
    void 连接测试参数非法时直接拒绝不发请求() {
        when(registry.envSpec()).thenReturn(new AiModelRegistry.ModelSpec(
                "https://api.deepseek.com/v1", OLD_KEY, "deepseek-flash",
                4096, 0.3, java.time.Duration.ofSeconds(60)));

        AiModelConfig probe = validForm();
        probe.setBaseUrl("ftp://example.com");

        AiModelConfigService.TestConnectionResult result = service.test(probe);

        assertFalse(result.ok());
        assertTrue(result.latencyMs() < 1000, "参数非法应该秒回，而不是等网络超时");
    }
}
